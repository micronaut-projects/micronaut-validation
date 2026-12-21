/*
 * Copyright 2017-2020 original authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.micronaut.validation.validator;

import io.micronaut.context.annotation.Requires;
import io.micronaut.core.annotation.Internal;
import io.micronaut.validation.validator.extractors.DefaultValueExtractors;
import io.micronaut.validation.validator.extractors.ValueExtractorDefinition;
import io.micronaut.validation.validator.extractors.ValueExtractorRegistry;
import jakarta.annotation.PreDestroy;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.validation.ClockProvider;
import jakarta.validation.ConstraintValidatorFactory;
import jakarta.validation.MessageInterpolator;
import jakarta.validation.ParameterNameProvider;
import jakarta.validation.TraversableResolver;
import jakarta.validation.ValidationException;
import jakarta.validation.ValidatorContext;
import jakarta.validation.ValidatorFactory;
import jakarta.validation.valueextraction.ValueExtractor;
import org.jspecify.annotations.Nullable;

import java.lang.ref.Cleaner;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Default validator factory implementation.
 *
 * @author graemerocher
 * @since 1.2.0
 */
@Requires(missingBeans = ValidatorFactory.class)
@Internal
@Singleton
public class DefaultValidatorFactory implements ValidatorFactory {

    private final Validator validator;
    private final ValidatorConfiguration configuration;
    // the validators closed with the factory. A validator of a context is created per call and nothing says
    // when its caller is done with it, so it is held weakly: one no longer in use is not kept until the
    // factory closes
    private final Set<DefaultValidator> ownedValidators = Collections.newSetFromMap(new WeakHashMap<>());
    // the initialized constraint validators of the validators of contexts, held by the factory, not by the
    // validator: one no longer in use releases them when collected, the others when the factory closes
    // with the cleaner registration of each, cancelled when the factory closes: a closed factory is not kept by
    // the cleaner up to the validators of its contexts are collected
    private final Map<ConstraintValidatorInstances, Cleaner.Cleanable> ownedInstances = new IdentityHashMap<>();
    // read without the monitor by getValidator: written under it once, when the factory closes
    private volatile boolean closed;

    /** The constructor. */
    public DefaultValidatorFactory() {
        this(new DefaultValidatorConfiguration());
    }

    /**
     * The constructor.
     *
     * @param configuration The configuration.
     */
    public DefaultValidatorFactory(ValidatorConfiguration configuration) {
        this(new DefaultValidator(configuration), configuration);
    }

    /**
     * Default constructor.
     *
     * @param validator The validator.
     * @param configuration The configuration.
     */
    @Inject
    public DefaultValidatorFactory(Validator validator, ValidatorConfiguration configuration) {
        this.validator = validator;
        this.configuration = configuration;
        if (validator instanceof DefaultValidator defaultValidator) {
            ownedValidators.add(defaultValidator);
        }
    }

    @Override
    public jakarta.validation.Validator getValidator() {
        requireOpen();
        return validator;
    }

    /**
     * A context over this factory. The context is a {@link MicronautValidatorContext}: cast it to register an extractor
     * described in full with {@link MicronautValidatorContext#addValueExtractor(ValueExtractorDefinition)}.
     *
     * @return The context
     */
    @Override
    public synchronized ValidatorContext usingContext() {
        requireOpen();
        return new DefaultFactoryValidatorContext(newValidatorConfiguration());
    }

    @Override
    public MessageInterpolator getMessageInterpolator() {
        requireOpen();
        return configuration.getMessageInterpolator();
    }

    @Override
    public TraversableResolver getTraversableResolver() {
        requireOpen();
        return configuration.getTraversableResolver();
    }

    @Override
    public ConstraintValidatorFactory getConstraintValidatorFactory() {
        requireOpen();
        return configuration.getConstraintValidatorFactory();
    }

    @Override
    public ParameterNameProvider getParameterNameProvider() {
        requireOpen();
        return configuration.getParameterNameProvider();
    }

    @Override
    public ClockProvider getClockProvider() {
        requireOpen();
        return configuration.getClockProvider();
    }

    @Override
    public <T> T unwrap(@Nullable Class<T> type) {
        requireOpen();
        if (type == null) {
            throw new ValidationException("Cannot unwrap a validator factory to a null type");
        }
        if (type.isInstance(this)) {
            return type.cast(this);
        }
        throw new ValidationException("Type " + type.getName() + " is not supported by unwrap");
    }

    @Override
    @PreDestroy
    public void close() {
        List<DefaultValidator> closing;
        List<ConstraintValidatorInstances> collected;
        synchronized (this) {
            if (closed) {
                return;
            }
            ownedValidators.forEach(DefaultValidator::checkCloseAllowed);
            closed = true;
            closing = List.copyOf(ownedValidators);
            ownedValidators.clear();
            collected = new ArrayList<>(ownedInstances.keySet());
            List<Cleaner.Cleanable> registrations = new ArrayList<>(ownedInstances.values());
            ownedInstances.clear();
            // the instances are released below: each registration, run now, finds nothing left to do
            registrations.forEach(Cleaner.Cleanable::clean);
        }
        RuntimeException failure = null;
        for (DefaultValidator owned : closing) {
            try {
                owned.close();
            } catch (RuntimeException e) {
                failure = addFailure(failure, e);
            }
        }
        // the validators of contexts collected before the factory closed: releasing is idempotent, so those
        // closed above are skipped
        for (ConstraintValidatorInstances instances : collected) {
            try {
                instances.close();
            } catch (RuntimeException e) {
                failure = addFailure(failure, e);
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    private static RuntimeException addFailure(@Nullable RuntimeException failure, RuntimeException e) {
        if (failure == null) {
            return e;
        }
        failure.addSuppressed(e);
        return failure;
    }

    private void requireOpen() {
        if (closed) {
            throw new ValidationException("Validator factory is closed");
        }
    }

    /**
     * Creates a validator for the given configuration.
     *
     * @param configuration The validator configuration
     * @return The validator
     * @since 5.3.0
     */
    protected jakarta.validation.Validator newValidator(ValidatorConfiguration configuration) {
        return new DefaultValidator(configuration);
    }

    private DefaultValidatorConfiguration newValidatorConfiguration() {
        return copyConfiguration(configuration);
    }

    private static DefaultValidatorConfiguration copyConfiguration(
            ValidatorConfiguration configuration) {
        DefaultValidatorConfiguration newValidatorConfiguration =
                new DefaultValidatorConfiguration();
        newValidatorConfiguration.setReflectionSupport(configuration.getReflectionSupport());
        newValidatorConfiguration.setStrictConstraintDefinitions(
                configuration.isStrictConstraintDefinitions());
        newValidatorConfiguration.setBeanIntrospector(configuration.getBeanIntrospector());
        newValidatorConfiguration.setConstraintValidatorOverrides(configuration.getConstraintValidatorOverrides());
        newValidatorConfiguration.setConstraintValidatorRegistry(configuration.getConstraintValidatorRegistry());
        newValidatorConfiguration.setValueExtractorRegistry(copyValueExtractorRegistry(configuration.getValueExtractorRegistry()));
        newValidatorConfiguration.setClockProvider(configuration.getClockProvider());
        newValidatorConfiguration.setTraversableResolver(configuration.getTraversableResolver());
        newValidatorConfiguration.setMessageInterpolator(configuration.getMessageInterpolator());
        newValidatorConfiguration.constraintValidatorFactory(configuration.getConstraintValidatorFactory());
        newValidatorConfiguration.setParameterNameProvider(configuration.getParameterNameProvider());
        newValidatorConfiguration.shareExecutionHandleLocator(configuration.getExecutionHandleLocator());
        newValidatorConfiguration.setConversionService(configuration.getConversionService());
        newValidatorConfiguration.setPrependPropertyPath(configuration.isPrependPropertyPath());
        return newValidatorConfiguration;
    }

    private static ValueExtractorRegistry copyValueExtractorRegistry(ValueExtractorRegistry valueExtractorRegistry) {
        if (valueExtractorRegistry instanceof DefaultValueExtractors defaultValueExtractors) {
            return new DefaultValueExtractors(defaultValueExtractors);
        }
        if (valueExtractorRegistry instanceof ContextValueExtractorRegistry contextRegistry) {
            // a validator of a context keeps the extractors the context registered so far
            return contextRegistry.snapshot();
        }
        // a registry of the application cannot be copied: the context keeps its own extractors over it
        return new ContextValueExtractorRegistry(valueExtractorRegistry);
    }

    private final class DefaultFactoryValidatorContext implements MicronautValidatorContext {

        private final DefaultValidatorConfiguration validatorConfiguration;

        private DefaultFactoryValidatorContext(DefaultValidatorConfiguration validatorConfiguration) {
            this.validatorConfiguration = validatorConfiguration;
        }

        @Override
        public MicronautValidatorContext messageInterpolator(@Nullable MessageInterpolator messageInterpolator) {
            // null restores the component of the factory, as the ValidatorContext contract has it
            validatorConfiguration.messageInterpolator(messageInterpolator == null ? configuration.getMessageInterpolator() : messageInterpolator);
            return this;
        }

        @Override
        public MicronautValidatorContext traversableResolver(@Nullable TraversableResolver traversableResolver) {
            validatorConfiguration.traversableResolver(traversableResolver == null ? configuration.getTraversableResolver() : traversableResolver);
            return this;
        }

        @Override
        public MicronautValidatorContext constraintValidatorFactory(@Nullable ConstraintValidatorFactory factory) {
            validatorConfiguration.constraintValidatorFactory(factory == null ? configuration.getConstraintValidatorFactory() : factory);
            return this;
        }

        @Override
        public MicronautValidatorContext parameterNameProvider(@Nullable ParameterNameProvider parameterNameProvider) {
            validatorConfiguration.parameterNameProvider(parameterNameProvider == null ? configuration.getParameterNameProvider() : parameterNameProvider);
            return this;
        }

        @Override
        public MicronautValidatorContext clockProvider(@Nullable ClockProvider clockProvider) {
            validatorConfiguration.clockProvider(clockProvider == null ? configuration.getClockProvider() : clockProvider);
            return this;
        }

        @Override
        public MicronautValidatorContext addValueExtractor(ValueExtractor<?> extractor) {
            validatorConfiguration.addValueExtractor(extractor);
            return this;
        }

        /**
         * Registers a value extractor described in full, so that nothing has to be read from its
         * class.
         *
         * @param definition The extractor and what it extracts
         * @param <T> The container type
         * @return This context
         * @since 5.3.0
         */
        @Override
        public <T> MicronautValidatorContext addValueExtractor(ValueExtractorDefinition<T> definition) {
            validatorConfiguration.addValueExtractor(definition);
            return this;
        }

        @Override
        public jakarta.validation.Validator getValidator() {
            synchronized (DefaultValidatorFactory.this) {
                requireOpen();
                jakarta.validation.Validator created =
                        newValidator(copyConfiguration(validatorConfiguration));
                if (created instanceof DefaultValidator defaultValidator) {
                    ownedValidators.add(defaultValidator);
                    ConstraintValidatorInstances instances = defaultValidator.validatorInstances();
                    ownedInstances.put(instances, Cleaners.CLEANER.register(defaultValidator, new ReleaseInstances(DefaultValidatorFactory.this, instances)));
                }
                return created;
            }
        }
    }

    /** The cleaner, created on the first validator of a context. */
    private static final class Cleaners {
        static final Cleaner CLEANER = Cleaner.create();
    }

    /**
     * Releases the constraint validators of a collected validator of a context, unless the factory closed first.
     *
     * @param factory   The factory
     * @param instances The instances of the validator
     */
    private record ReleaseInstances(DefaultValidatorFactory factory,
                                    ConstraintValidatorInstances instances) implements Runnable {
        @Override
        public void run() {
            synchronized (factory) {
                if (factory.ownedInstances.remove(instances) == null) {
                    return;
                }
            }
            try {
                instances.close();
            } catch (RuntimeException e) {
                // nobody to report to on the cleaner thread; the validator is gone
            }
        }
    }
}
