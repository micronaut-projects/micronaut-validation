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

import io.micronaut.context.BeanContext;
import io.micronaut.context.ExecutionHandleLocator;
import io.micronaut.context.annotation.ConfigurationProperties;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.beans.BeanIntrospector;
import io.micronaut.core.convert.ConversionService;
import io.micronaut.core.convert.ConversionServiceAware;
import io.micronaut.core.type.Argument;
import io.micronaut.core.util.SupplierUtil;
import io.micronaut.core.util.Toggleable;
import io.micronaut.inject.BeanDefinition;
import io.micronaut.inject.ExecutableMethod;
import io.micronaut.validation.validator.constraints.ConstraintValidatorRegistry;
import io.micronaut.validation.validator.constraints.ConstraintValidatorTargetResolver;
import io.micronaut.validation.validator.constraints.DefaultConstraintValidators;
import io.micronaut.validation.validator.constraints.DefaultInternalConstraintValidatorFactory;
import io.micronaut.validation.validator.constraints.InternalConstraintValidatorFactory;
import io.micronaut.validation.validator.extractors.DefaultValueExtractors;
import io.micronaut.validation.validator.extractors.ValueExtractorDefinition;
import io.micronaut.validation.validator.extractors.ValueExtractorRegistry;
import io.micronaut.validation.validator.messages.DefaultMessageInterpolator;
import io.micronaut.validation.validator.messages.DefaultMessages;
import jakarta.inject.Inject;
import jakarta.validation.BootstrapConfiguration;
import jakarta.validation.ClockProvider;
import jakarta.validation.ConstraintTarget;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorFactory;
import jakarta.validation.MessageInterpolator;
import jakarta.validation.ParameterNameProvider;
import jakarta.validation.Path;
import jakarta.validation.TraversableResolver;
import jakarta.validation.ValidationException;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorContext;
import jakarta.validation.executable.ExecutableType;
import jakarta.validation.valueextraction.ValueExtractor;
import org.jspecify.annotations.Nullable;

import java.lang.annotation.ElementType;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.WildcardType;
import java.util.Collection;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * The default configuration for the validator.
 *
 * @author graemerocher
 * @since 1.2
 */
// the validator plumbing a factory hands its contexts is no configuration property
@ConfigurationProperties(value = ValidatorConfiguration.PREFIX,
    excludes = {"reflectionSupport", "constraintValidatorOverrides", "configuredConstraintValidatorFactory", "bootstrapConfiguration"})
public class DefaultValidatorConfiguration implements ValidatorConfiguration, Toggleable, ValidatorContext, ConversionServiceAware {

    @Nullable
    private InternalConstraintValidatorFactory constraintValidatorFactory;

    @Nullable
    private ConstraintValidatorFactory configuredConstraintValidatorFactory;

    @Nullable
    private ConstraintValidatorRegistry constraintValidatorRegistry;

    @Nullable
    private ValueExtractorRegistry valueExtractorRegistry;

    @Nullable
    private ClockProvider clockProvider;

    private final Supplier<ClockProvider> defaultClockProvider = SupplierUtil.memoized(DefaultClockProvider::new);

    @Nullable
    private TraversableResolver traversableResolver;

    private final Supplier<TraversableResolver> defaultTraversableResolver = SupplierUtil.memoized(TraverseAll::new);

    private final Supplier<MessageInterpolator> defaultMessageInterpolator =
        SupplierUtil.memoized(() -> new DefaultMessageInterpolator(new DefaultMessages(), null));

    @Nullable
    private MessageInterpolator messageInterpolator;

    @Nullable
    private ParameterNameProvider defaultParameterNameProvider;

    @Nullable
    private ParameterNameProvider parameterNameProvider;

    @Nullable
    private ExecutionHandleLocator executionHandleLocator;

    private ConversionService conversionService = ConversionService.SHARED;

    private ReflectionSupport reflectionSupport = ReflectionSupport.get();
    private BeanIntrospector beanIntrospector = reflectionSupport.introspector();
    // whether the metadata access was set explicitly rather than derived
    private boolean metadataConfigured;
    private ConstraintValidatorOverrides constraintValidatorOverrides = ConstraintValidatorOverrides.NONE;

    private boolean enabled = true;
    @Nullable
    private Boolean executableValidationEnabled;
    @Nullable
    private Set<ExecutableType> defaultValidatedExecutableTypes;
    // the bootstrap configuration of the Jakarta Validation modules, read when interception first asks for it
    @Nullable
    private Supplier<BootstrapConfiguration> bootstrapConfiguration;
    private boolean prependPropertyPath = true;
    private boolean strictConstraintDefinitions = false;

    /**
     * Sets the conversion service.
     *
     * @param conversionService The conversion service
     */
    @Inject
    @Override
    public void setConversionService(ConversionService conversionService) {
        this.conversionService = conversionService;
    }

    @Override
    public ConversionService getConversionService() {
        return conversionService;
    }

    @Override
    public ConstraintValidatorRegistry getConstraintValidatorRegistry() {
        if (constraintValidatorRegistry == null) {
            constraintValidatorRegistry = new DefaultConstraintValidators();
        }
        return constraintValidatorRegistry;
    }

    @Override
    public ConstraintValidatorFactory getConstraintValidatorFactory() {
        if (configuredConstraintValidatorFactory != null) {
            return configuredConstraintValidatorFactory;
        }
        return getInternalConstraintValidatorFactory();
    }

    @Override
    @Internal
    public final InternalConstraintValidatorFactory getInternalConstraintValidatorFactory() {
        if (constraintValidatorFactory == null) {
            constraintValidatorFactory = new DefaultInternalConstraintValidatorFactory(beanIntrospector, null, reflectionSupport);
        }
        return constraintValidatorFactory;
    }

    /**
     * Inject internal {@link InternalConstraintValidatorFactory}.
     * @param constraintValidatorFactory the factory
     */
    @Internal
    @Inject
    void setInternalConstraintValidatorFactory(InternalConstraintValidatorFactory constraintValidatorFactory) {
        this.constraintValidatorFactory = constraintValidatorFactory;
    }

    @Override
    public boolean isEnabled() {
        return enabled;
    }

    /**
     * Sets whether Micronaut's validator is enabled.
     *
     * @param enabled True if it is
     * @return this configuration
     */
    public DefaultValidatorConfiguration setEnabled(boolean enabled) {
        this.enabled = enabled;
        return this;
    }

    @Override
    public boolean isExecutableValidationEnabled() {
        Boolean configured = executableValidationEnabled;
        if (configured != null) {
            return configured;
        }
        Supplier<BootstrapConfiguration> bootstrap = bootstrapConfiguration;
        return bootstrap == null || bootstrap.get().isExecutableValidationEnabled();
    }

    /**
     * Sets whether method interception validates executables at all. With {@code false} no intercepted method is
     * validated, whatever {@code @ValidateOnExecution} declares.
     * <p>
     * Default: true, or what {@code META-INF/validation.xml} declares with the Jakarta Validation modules
     *
     * @param executableValidationEnabled Whether method interception validates executables
     * @return this configuration
     * @since 5.3.0
     */
    public DefaultValidatorConfiguration setExecutableValidationEnabled(boolean executableValidationEnabled) {
        this.executableValidationEnabled = executableValidationEnabled;
        return this;
    }

    @Override
    public Set<ExecutableType> getDefaultValidatedExecutableTypes() {
        Set<ExecutableType> configured = defaultValidatedExecutableTypes;
        if (configured != null) {
            return configured;
        }
        Supplier<BootstrapConfiguration> bootstrap = bootstrapConfiguration;
        return bootstrap == null ? MICRONAUT_VALIDATED_EXECUTABLE_TYPES : normalized(bootstrap.get().getDefaultValidatedExecutableTypes());
    }

    /**
     * Sets the kinds of executables method interception validates when {@code @ValidateOnExecution} does not decide
     * for a method: {@code GETTER_METHODS} for the getters, {@code NON_GETTER_METHODS} for the other methods,
     * {@code ALL} for both and {@code NONE} for neither. {@code CONSTRUCTORS} is accepted and has no effect, as the
     * constructor of a bean is not validated when it is created.
     * <p>
     * Default: {@code GETTER_METHODS, NON_GETTER_METHODS}, or what {@code META-INF/validation.xml} declares, by default
     * {@code CONSTRUCTORS, NON_GETTER_METHODS}, with the Jakarta Validation modules
     *
     * @param defaultValidatedExecutableTypes The executable types validated by default
     * @return this configuration
     * @since 5.3.0
     */
    public DefaultValidatorConfiguration setDefaultValidatedExecutableTypes(Collection<ExecutableType> defaultValidatedExecutableTypes) {
        this.defaultValidatedExecutableTypes = normalized(defaultValidatedExecutableTypes);
        return this;
    }

    /**
     * Internal to the Jakarta Validation modules: the bootstrap configuration whose executable validation settings
     * apply where none is configured, read on first use.
     *
     * @param bootstrapConfiguration The bootstrap configuration
     * @return this configuration
     * @since 5.3.0
     */
    @Internal
    public DefaultValidatorConfiguration setBootstrapConfiguration(Supplier<BootstrapConfiguration> bootstrapConfiguration) {
        this.bootstrapConfiguration = SupplierUtil.memoized(bootstrapConfiguration);
        return this;
    }

    /**
     * The executable types as interception reads them: {@code ALL} stands for every type, {@code IMPLICIT} for
     * the default ones, constructors and non-getter methods, as the reference implementation reads it, and
     * {@code NONE} for none of them.
     */
    private static Set<ExecutableType> normalized(Collection<ExecutableType> types) {
        if (types.contains(ExecutableType.ALL)) {
            return Set.of(ExecutableType.CONSTRUCTORS, ExecutableType.GETTER_METHODS, ExecutableType.NON_GETTER_METHODS);
        }
        Set<ExecutableType> normalized = new HashSet<>(types.size());
        for (ExecutableType type : types) {
            if (type == ExecutableType.IMPLICIT) {
                normalized.add(ExecutableType.CONSTRUCTORS);
                normalized.add(ExecutableType.NON_GETTER_METHODS);
            } else if (type != ExecutableType.NONE) {
                normalized.add(type);
            }
        }
        return Set.copyOf(normalized);
    }

    @Override
    public boolean isPrependPropertyPath() {
        return prependPropertyPath;
    }

    /**
     * If true, then the path to the property will be automatically added to the error message.
     * <p>
     * Default: true
     *
     * @param prependPropertyPath If true, then the path to the property will be automatically added to the error message.
     * @return this configuration
     */
    public DefaultValidatorConfiguration setPrependPropertyPath(boolean prependPropertyPath) {
        this.prependPropertyPath = prependPropertyPath;
        return this;
    }

    @Override
    public boolean isStrictConstraintDefinitions() {
        return strictConstraintDefinitions;
    }

    /**
     * Whether constraint definitions are checked against the Jakarta Validation rules.
     * <p>
     * Default: false
     *
     * @param strictConstraintDefinitions Whether constraint definitions are checked
     * @return this configuration
     * @since 5.3.0
     */
    public DefaultValidatorConfiguration setStrictConstraintDefinitions(boolean strictConstraintDefinitions) {
        this.strictConstraintDefinitions = strictConstraintDefinitions;
        return this;
    }

    /**
     * Sets the constraint validator registry to use.
     *
     * @param constraintValidatorRegistry The registry to use
     * @return this configuration
     */
    @Inject
    public DefaultValidatorConfiguration setConstraintValidatorRegistry(@Nullable ConstraintValidatorRegistry constraintValidatorRegistry) {
        this.constraintValidatorRegistry = constraintValidatorRegistry;
        return this;
    }

    @Override
    public ValueExtractorRegistry getValueExtractorRegistry() {
        if (valueExtractorRegistry == null) {
            valueExtractorRegistry = new DefaultValueExtractors();
        }
        return valueExtractorRegistry;
    }

    /**
     * Sets the value extractor registry use.
     *
     * @param valueExtractorRegistry The registry
     * @return this configuration
     */
    @Inject
    public DefaultValidatorConfiguration setValueExtractorRegistry(@Nullable ValueExtractorRegistry valueExtractorRegistry) {
        this.valueExtractorRegistry = valueExtractorRegistry;
        return this;
    }

    @Override
    public ClockProvider getClockProvider() {
        if (clockProvider == null) {
            return getDefaultClockProvider();
        }
        return clockProvider;
    }

    @Override
    public ClockProvider getDefaultClockProvider() {
        return defaultClockProvider.get();
    }

    /**
     * Sets the clock provider to use.
     *
     * @param clockProvider The clock provider
     * @return this configuration
     */
    @Inject
    public DefaultValidatorConfiguration setClockProvider(@Nullable ClockProvider clockProvider) {
        this.clockProvider = clockProvider;
        return this;
    }

    @Override
    public TraversableResolver getDefaultTraversableResolver() {
        return defaultTraversableResolver.get();
    }

    @Override
    public TraversableResolver getTraversableResolver() {
        if (traversableResolver == null) {
            return getDefaultTraversableResolver();
        }
        return traversableResolver;
    }

    /**
     * Sets the traversable resolver to use.
     *
     * @param traversableResolver The resolver
     * @return This configuration
     */
    @Inject
    public DefaultValidatorConfiguration setTraversableResolver(@Nullable TraversableResolver traversableResolver) {
        this.traversableResolver = traversableResolver;
        return this;
    }

    @Override
    public MessageInterpolator getMessageInterpolator() {
        if (messageInterpolator == null) {
            return getDefaultMessageInterpolator();
        }
        return messageInterpolator;
    }

    @Override
    public MessageInterpolator getDefaultMessageInterpolator() {
        return defaultMessageInterpolator.get();
    }

    /**
     * Sets the message interpolator to use.
     *
     * @param messageInterpolator The message interpolator
     * @return this configuration
     */
    @Inject
    public DefaultValidatorConfiguration setMessageInterpolator(@Nullable MessageInterpolator messageInterpolator) {
        this.messageInterpolator = messageInterpolator;
        return this;
    }

    @Override
    public ParameterNameProvider getParameterNameProvider() {
        if (parameterNameProvider == null) {
            return getDefaultParameterNameProvider();
        }
        return parameterNameProvider;
    }

    @Override
    public ParameterNameProvider getDefaultParameterNameProvider() {
        if (defaultParameterNameProvider == null) {
            defaultParameterNameProvider = new DefaultParameterNameProvider(reflectionSupport);
        }
        return defaultParameterNameProvider;
    }

    /**
     * Sets the parameter name provider to use.
     * A {@link ParameterNameProvider} bean of the application is injected here and names the parameters of
     * every validated executable.
     *
     * @param parameterNameProvider The parameter name provider
     * @return this configuration
     * @since 5.3.0
     */
    @Inject
    public DefaultValidatorConfiguration setParameterNameProvider(@Nullable ParameterNameProvider parameterNameProvider) {
        this.parameterNameProvider = parameterNameProvider;
        return this;
    }

    @Override
    public ExecutionHandleLocator getExecutionHandleLocator() {
        if (executionHandleLocator == null) {
            executionHandleLocator = ExecutionHandleLocator.EMPTY;
        }
        return executionHandleLocator;
    }

    /**
     * Shares the execution handle locator of another configuration: a context derived from a factory reads the
     * methods of the beans its factory reads.
     *
     * @param executionHandleLocator The execution handle locator
     */
    void shareExecutionHandleLocator(ExecutionHandleLocator executionHandleLocator) {
        this.executionHandleLocator = executionHandleLocator;
    }

    /**
     * Sets the execution handler locator to use.
     *
     * @param beanContext The beanContext
     * @return this configuration
     */
    @Inject
    public DefaultValidatorConfiguration setExecutionHandleLocator(@Nullable BeanContext beanContext) {
        if (beanContext != null && !metadataConfigured && reflectionSupport.classLoader() != beanContext.getClassLoader()) {
            // a configuration the context manages reads the metadata of the loader of the context, as its constraint
            // validator factory does, rather than the one of the thread that happened to create it
            reflectionSupport = reflectionSupport.withClassLoader(beanContext.getClassLoader());
            beanIntrospector = reflectionSupport.introspector();
            defaultParameterNameProvider = null;
        }
        this.executionHandleLocator = new ExecutionHandleLocator() {

            @Override
            public <T, R> Optional<ExecutableMethod<T, R>> findExecutableMethod(Class<T> beanType, String method, Class<?>... arguments) {
                if (beanType == null || beanContext == null) {
                    return Optional.empty();
                }
                Collection<BeanDefinition<T>> definitions = beanContext.getBeanDefinitions(beanType);
                if (definitions.isEmpty()) {
                    return Optional.empty();
                }
                Optional<BeanDefinition<T>> optionalBeanDefinition = definitions.stream().filter(bd -> bd.getBeanType().equals(beanType)).findFirst();
                if (optionalBeanDefinition.isPresent()) {
                    Optional<ExecutableMethod<T, R>> foundMethod = optionalBeanDefinition.get().findMethod(method, arguments);
                    if (foundMethod.isPresent()) {
                        return foundMethod;
                    }
                }
                BeanDefinition<T> beanDefinition = definitions.iterator().next();
                Optional<ExecutableMethod<T, R>> foundMethod = beanDefinition.findMethod(method, arguments);
                if (foundMethod.isPresent()) {
                    return foundMethod;
                }
                return beanDefinition.<R>findPossibleMethods(method).findFirst();
            }
        };
        return this;
    }

    @Override
    public ValidatorContext messageInterpolator(MessageInterpolator messageInterpolator) {
        this.messageInterpolator = messageInterpolator;
        return this;
    }

    @Override
    public ValidatorContext traversableResolver(TraversableResolver traversableResolver) {
        this.traversableResolver = traversableResolver;
        return this;
    }

    @Override
    public ValidatorContext constraintValidatorFactory(ConstraintValidatorFactory factory) {
        this.configuredConstraintValidatorFactory = factory;
        this.constraintValidatorFactory = toInternalConstraintValidatorFactory(factory, reflectionSupport);
        return this;
    }

    static InternalConstraintValidatorFactory toInternalConstraintValidatorFactory(ConstraintValidatorFactory factory, ReflectionSupport reflectionSupport) {
        if (factory instanceof InternalConstraintValidatorFactory internalConstraintValidatorFactory) {
            return internalConstraintValidatorFactory;
        }
        return new DelegatingInternalConstraintValidatorFactory(factory, reflectionSupport);
    }

    @Override
    public ValidatorContext parameterNameProvider(ParameterNameProvider parameterNameProvider) {
        return setParameterNameProvider(parameterNameProvider);
    }

    @Override
    public ValidatorContext clockProvider(ClockProvider clockProvider) {
        this.clockProvider = clockProvider;
        return this;
    }

    @Override
    public ValidatorContext addValueExtractor(ValueExtractor<?> extractor) {
        addValueExtractor(extractor, false);
        return this;
    }

    /**
     * Registers a value extractor described in full, so that nothing has to be read from its class.
     *
     * <p>The specification registers an extractor as an instance and says nothing else about it, so
     * {@link #addValueExtractor(ValueExtractor)} has to read the {@code ValueExtractor} signature the class
     * declares, which needs {@code micronaut-validation-reflection}. This overload takes that description
     * instead: the container type, the extracted type, which type argument carries the extracted value, and
     * whether the value is unwrapped by default.</p>
     *
     * @param definition The extractor and what it extracts
     * @param <T>        The container type
     * @return This context
     * @since 5.3.0
     */
    public <T> DefaultValidatorConfiguration addValueExtractor(ValueExtractorDefinition<T> definition) {
        getValueExtractorRegistry().addValueExtractor(definition);
        return this;
    }

    /**
     * Replaces a value extractor for the same container type and type argument if present.
     *
     * @param extractor The extractor
     * @since 5.3.0
     */
    public void replaceValueExtractor(ValueExtractor<?> extractor) {
        addValueExtractor(extractor, true);
    }

    /**
     * Replaces a value extractor described in full, for the same container type and type argument if present.
     *
     * @param definition The extractor and what it extracts
     * @param <T>        The container type
     * @since 5.3.0
     */
    public <T> void replaceValueExtractor(ValueExtractorDefinition<T> definition) {
        getValueExtractorRegistry().replaceValueExtractor(definition);
    }

    private void addValueExtractor(ValueExtractor<?> extractor, boolean replace) {
        ValueExtractorRegistry valueExtractorRegistry1 = getValueExtractorRegistry();
        Argument<ValueExtractor<Object>> argument =
            (Argument<ValueExtractor<Object>>) reflectionSupport.valueExtractorArgument(extractor.getClass());
        // the specification requires @ExtractedValue of an extractor registered through its API
        ValueExtractorDefinition<Object> definition = new ValueExtractorDefinition<>(
            argument,
            (ValueExtractor<Object>) extractor,
            false
        );
        if (replace) {
            valueExtractorRegistry1.replaceValueExtractor(definition);
        } else {
            valueExtractorRegistry1.addValueExtractor(definition);
        }
    }

    @Override
    public Validator getValidator() {
        return new DefaultValidator(this);
    }

    @Override
    public BeanIntrospector getBeanIntrospector() {
        return beanIntrospector;
    }

    public final void setBeanIntrospector(BeanIntrospector beanIntrospector) {
        this.metadataConfigured = true;
        this.reflectionSupport = reflectionSupport.withIntrospector(beanIntrospector);
        // the introspector as the support reads it: without the reflection module, its generated introspections
        this.beanIntrospector = reflectionSupport.introspector();
        this.defaultParameterNameProvider = null;
        if (constraintValidatorFactory == null || constraintValidatorFactory instanceof DefaultInternalConstraintValidatorFactory) {
            constraintValidatorFactory = new DefaultInternalConstraintValidatorFactory(this.beanIntrospector, null, reflectionSupport);
        }
    }

    @Override
    @Internal
    public ConstraintValidatorOverrides getConstraintValidatorOverrides() {
        return constraintValidatorOverrides;
    }

    /**
     * Sets the validators a configuration defines for the constraints.
     *
     * @param constraintValidatorOverrides The configured validators
     */
    @Internal
    public final void setConstraintValidatorOverrides(ConstraintValidatorOverrides constraintValidatorOverrides) {
        this.constraintValidatorOverrides = constraintValidatorOverrides;
    }

    @Override
    @Internal
    public ReflectionSupport getReflectionSupport() {
        return reflectionSupport;
    }

    /**
     * Sets the access provider used by this factory and its derived contexts.
     * Configure it before constructing validators or their constraint validator factory.
     * @param reflectionSupport The application access provider
     */
    @Internal
    public final void setReflectionSupport(ReflectionSupport reflectionSupport) {
        this.metadataConfigured = true;
        this.reflectionSupport = reflectionSupport;
        this.defaultParameterNameProvider = null;
    }

    /**
     * Erases a caller-supplied generic signature.
     *
     * @param type The signature
     * @return The raw class, retaining the historical Object[] erasure for generic arrays
     * @deprecated Use {@link Argument#getType()} on a generated argument instead.
     */
    @Deprecated(since = "5.3.0", forRemoval = true)
    public static Class<?> getClassFromType(Type type) {
        // a signature the caller holds, taken apart without reading a class
        if (type instanceof Class<?> classType) {
            return classType;
        }
        if (type instanceof ParameterizedType parameterizedType) {
            return getClassFromType(parameterizedType.getRawType());
        }
        if (type instanceof GenericArrayType) {
            return Object[].class;
        }
        if (type instanceof WildcardType wildcardType) {
            return getClassFromType(wildcardType.getUpperBounds()[0]);
        }
        throw new IllegalArgumentException("Unknown type: " + type);
    }

    private record DelegatingInternalConstraintValidatorFactory(
        ConstraintValidatorFactory delegate, ReflectionSupport reflectionSupport
    ) implements InternalConstraintValidatorFactory {

        @Override
        public <T extends ConstraintValidator<?, ?>> T getInstance(Class<T> key) {
            return getRequiredInstance(key);
        }

        @Override
        public void releaseInstance(ConstraintValidator<?, ?> instance) {
            delegate.releaseInstance(instance);
        }

        @Override
        public <T extends ConstraintValidator<?, ?>> @Nullable T getInstance(Class<T> validatorType,
                                                                                      Class<?> targetType,
                                                                                      ConstraintTarget constraintTarget) {
            if (!isCompatible(validatorType, targetType, constraintTarget)) {
                return null;
            }
            return getRequiredInstance(validatorType);
        }

        private <T extends ConstraintValidator<?, ?>> T getRequiredInstance(Class<T> validatorType) {
            T validator = delegate.getInstance(validatorType);
            if (validator == null) {
                throw new ValidationException("ConstraintValidatorFactory returned null for " + validatorType.getName());
            }
            return validator;
        }

        private boolean isCompatible(Class<? extends ConstraintValidator<?, ?>> validatorType,
                                            Class<?> targetType,
                                            ConstraintTarget constraintTarget) {
            Class<?> validatorTargetType = ConstraintValidatorTargetResolver.getTargetType(reflectionSupport, validatorType);
            Class<?> resolvedTargetType = ConstraintValidatorTargetResolver.resolveTargetType(targetType);
            return ConstraintValidatorTargetResolver.allowsConstraintTarget(ConstraintValidatorTargetResolver.validationTargets(reflectionSupport, validatorType), constraintTarget)
                && validatorTargetType.isAssignableFrom(resolvedTargetType);
        }
    }

    /**
     * The default resolver: everything is reachable and cascadable. The validator recognizes it and skips
     * building the paths it would be asked about.
     */
    static final class TraverseAll implements TraversableResolver {
        @Override
        public boolean isReachable(Object object, Path.Node node, Class<?> rootType, Path path, ElementType elementType) {
            return true;
        }

        @Override
        public boolean isCascadable(Object object, Path.Node node, Class<?> rootType, Path path, ElementType elementType) {
            return true;
        }
    }
}
