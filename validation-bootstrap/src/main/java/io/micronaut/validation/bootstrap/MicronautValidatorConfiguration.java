/*
 * Copyright 2017-2026 original authors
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
package io.micronaut.validation.bootstrap;

import io.micronaut.context.ApplicationContext;
import io.micronaut.context.ApplicationContextBuilder;
import io.micronaut.context.env.PropertySource;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.beans.BeanIntrospector;
import io.micronaut.validation.validator.DefaultValidator;
import io.micronaut.validation.validator.DefaultValidatorConfiguration;
import io.micronaut.validation.validator.ReflectionSupport;
import io.micronaut.validation.validator.Validator;
import io.micronaut.validation.validator.ValidatorConfiguration;
import io.micronaut.validation.validator.constraints.DefaultInternalConstraintValidatorFactory;
import jakarta.validation.BootstrapConfiguration;
import jakarta.validation.ClockProvider;
import jakarta.validation.Configuration;
import jakarta.validation.ConstraintValidatorFactory;
import jakarta.validation.MessageInterpolator;
import jakarta.validation.ParameterNameProvider;
import jakarta.validation.TraversableResolver;
import jakarta.validation.ValidationException;
import jakarta.validation.ValidationProviderResolver;
import jakarta.validation.ValidatorFactory;
import jakarta.validation.spi.BootstrapState;
import jakarta.validation.spi.ConfigurationState;
import jakarta.validation.spi.ValidationProvider;
import jakarta.validation.valueextraction.ValueExtractor;
import org.jspecify.annotations.Nullable;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Internal Jakarta Validation {@link Configuration} implementation used by {@link
 * MicronautValidationProvider} during ServiceLoader bootstrap.
 *
 * <p>Public because it is the provider-specific configuration type of {@link MicronautValidationProvider}:
 * {@code Validation.byProvider(MicronautValidationProvider.class).configure()} returns it, and a caller outside this
 * package could not invoke its methods otherwise. It is not a stable API.</p>
 *
 * @since 5.3.0
 */
@Internal
public final class MicronautValidatorConfiguration
        implements Configuration<MicronautValidatorConfiguration>, ConfigurationState {

    private static final String BOOTSTRAP_PROPERTY_SOURCE = "micronaut-validation-bootstrap";
    private static final Set<String> BOOTSTRAP_PACKAGES = Set.of(
        "io.micronaut.validation",
        "io.micronaut.inject",
        "io.micronaut.context",
        "io.micronaut.core.convert",
        "io.micronaut.core.io.service"
    );

    // a Jakarta Validation provider checks the constraint definitions
    private final DefaultValidatorConfiguration defaults = new DefaultValidatorConfiguration().setStrictConstraintDefinitions(true);
    private final List<byte[]> mappingStreams = new ArrayList<>();
    private final Set<ValueExtractor<?>> valueExtractors = new LinkedHashSet<>();
    private final Map<String, String> properties = new LinkedHashMap<>();
    // the instances of the classes the XML configuration names, created once per name and type
    private final Map<String, Object> xmlInstances = new ConcurrentHashMap<>();
    private final ClassLoader classLoader;
    @Nullable
    private final BootstrapState bootstrapState;
    private final boolean honorXmlDefaultProvider;
    @Nullable
    private BootstrapConfiguration bootstrapConfiguration;

    private boolean ignoreXmlConfiguration;
    @Nullable
    private MessageInterpolator messageInterpolator;
    @Nullable
    private MessageInterpolator defaultMessageInterpolator;
    @Nullable
    private TraversableResolver traversableResolver;
    @Nullable
    private ConstraintValidatorFactory constraintValidatorFactory;
    @Nullable
    private ParameterNameProvider parameterNameProvider;
    @Nullable
    private ClockProvider clockProvider;
    private boolean messageInterpolatorConfigured;
    private boolean traversableResolverConfigured;
    private boolean constraintValidatorFactoryConfigured;
    private boolean parameterNameProviderConfigured;
    private boolean clockProviderConfigured;

    /** Creates a configuration. */
    public MicronautValidatorConfiguration() {
        this(null, true);
    }

    MicronautValidatorConfiguration(@Nullable BootstrapState bootstrapState, boolean honorXmlDefaultProvider) {
        this.bootstrapState = bootstrapState;
        this.honorXmlDefaultProvider = honorXmlDefaultProvider;
        ClassLoader classLoader = Thread.currentThread().getContextClassLoader();
        if (classLoader == null) {
            classLoader = MicronautValidatorConfiguration.class.getClassLoader();
        }
        this.classLoader = classLoader;
        defaults.setBeanIntrospector(BeanIntrospector.forClassLoader(classLoader));
    }

    /**
     * The XML bootstrap configuration, loaded on first use: a caller ignoring XML never has it parsed.
     */
    private BootstrapConfiguration bootstrapConfiguration() {
        BootstrapConfiguration configuration = bootstrapConfiguration;
        if (configuration == null) {
            if (!ignoreXmlConfiguration && BootstrapServiceDiscovery.configurationLoaders(classLoader).isEmpty()
                && classLoader.getResource("META-INF/validation.xml") != null) {
                // a file the provider would silently drop: the configuration it holds must not be lost unnoticed
                throw new ValidationException("META-INF/validation.xml is present but micronaut-validation-xml, which reads it, is not on the class path:"
                    + " add it, or call ignoreXmlConfiguration()");
            }
            configuration = loadBootstrapConfiguration(classLoader);
            bootstrapConfiguration = configuration;
        }
        return configuration;
    }

    /**
     * The bootstrap configuration {@code META-INF/validation.xml} declares, read by the loaders on the class path,
     * the empty one without a file or a loader.
     *
     * @param classLoader The class loader of the file
     * @return The bootstrap configuration
     */
    static BootstrapConfiguration loadBootstrapConfiguration(ClassLoader classLoader) {
        return BootstrapServiceDiscovery.configurationLoaders(classLoader)
            .stream()
            .map(loader -> loader.load(classLoader))
            .flatMap(Optional::stream)
            .findFirst()
            .orElseGet(DefaultBootstrapConfiguration::empty);
    }

    @Override
    public MicronautValidatorConfiguration ignoreXmlConfiguration() {
        ignoreXmlConfiguration = true;
        return this;
    }

    @Override
    public MicronautValidatorConfiguration messageInterpolator(@Nullable MessageInterpolator interpolator) {
        messageInterpolator = interpolator;
        messageInterpolatorConfigured = true;
        return this;
    }

    @Override
    public MicronautValidatorConfiguration traversableResolver(@Nullable TraversableResolver resolver) {
        traversableResolver = resolver;
        traversableResolverConfigured = true;
        return this;
    }

    @Override
    public MicronautValidatorConfiguration constraintValidatorFactory(@Nullable ConstraintValidatorFactory constraintValidatorFactory) {
        this.constraintValidatorFactory = constraintValidatorFactory;
        constraintValidatorFactoryConfigured = true;
        return this;
    }

    @Override
    public MicronautValidatorConfiguration parameterNameProvider(@Nullable ParameterNameProvider parameterNameProvider) {
        this.parameterNameProvider = parameterNameProvider;
        parameterNameProviderConfigured = true;
        return this;
    }

    @Override
    public MicronautValidatorConfiguration clockProvider(@Nullable ClockProvider clockProvider) {
        this.clockProvider = clockProvider;
        clockProviderConfigured = true;
        return this;
    }

    @Override
    public MicronautValidatorConfiguration addValueExtractor(ValueExtractor<?> extractor) {
        if (extractor == null) {
            throw new IllegalArgumentException("The value extractor cannot be null");
        }
        defaults.addValueExtractor(extractor);
        valueExtractors.add(extractor);
        return this;
    }

    @Override
    public MicronautValidatorConfiguration addMapping(InputStream stream) {
        if (stream == null) {
            throw new IllegalArgumentException("The constraint mapping stream cannot be null");
        }
        // the stream belongs to the caller, which closes it
        try {
            mappingStreams.add(stream.readAllBytes());
        } catch (IOException e) {
            throw new ValidationException("Cannot read constraint mapping stream", e);
        }
        return this;
    }

    @Override
    public MicronautValidatorConfiguration addProperty(String name, @Nullable String value) {
        if (name == null) {
            throw new IllegalArgumentException("The property name cannot be null");
        }
        // a property without value is ignored, as the reference implementation ignores it
        if (value != null) {
            properties.put(name, value);
        }
        return this;
    }

    @Override
    public MessageInterpolator getDefaultMessageInterpolator() {
        if (defaultMessageInterpolator == null) {
            defaultMessageInterpolator = createElMessageInterpolator().orElseGet(defaults::getDefaultMessageInterpolator);
        }
        return defaultMessageInterpolator;
    }

    @Override
    public TraversableResolver getDefaultTraversableResolver() {
        return defaults.getDefaultTraversableResolver();
    }

    @Override
    public ConstraintValidatorFactory getDefaultConstraintValidatorFactory() {
        return defaults.getConstraintValidatorFactory();
    }

    @Override
    public ParameterNameProvider getDefaultParameterNameProvider() {
        return defaults.getDefaultParameterNameProvider();
    }

    @Override
    public ClockProvider getDefaultClockProvider() {
        return defaults.getDefaultClockProvider();
    }

    @Override
    public BootstrapConfiguration getBootstrapConfiguration() {
        return bootstrapConfiguration();
    }

    @Override
    public ValidatorFactory buildValidatorFactory() {
        if (honorXmlDefaultProvider && !ignoreXmlConfiguration) {
            Optional<ValidatorFactory> defaultProviderFactory = buildXmlDefaultProviderFactory();
            if (defaultProviderFactory.isPresent()) {
                return defaultProviderFactory.get();
            }
        }
        return buildValidatorFactoryInternal(this);
    }

    @Override
    public boolean isIgnoreXmlConfiguration() {
        return ignoreXmlConfiguration;
    }

    @Override
    public MessageInterpolator getMessageInterpolator() {
        if (messageInterpolator != null) {
            return messageInterpolator;
        }
        if (!ignoreXmlConfiguration && bootstrapConfiguration().getMessageInterpolatorClassName() != null) {
            return xmlInstance(bootstrapConfiguration().getMessageInterpolatorClassName(), MessageInterpolator.class);
        }
        return getDefaultMessageInterpolator();
    }

    @Override
    public Set<InputStream> getMappingStreams() {
        Set<InputStream> streams = new LinkedHashSet<>();
        for (byte[] mappingStream : mappingStreams) {
            streams.add(new ByteArrayInputStream(mappingStream));
        }
        try {
            if (!ignoreXmlConfiguration) {
            for (String mappingPath : bootstrapConfiguration().getConstraintMappingResourcePaths()) {
                streams.add(getConstraintMappingResource(mappingPath));
            }
        }
        return Set.copyOf(streams);
        } catch (RuntimeException failure) {
            for (InputStream stream : streams) {
                try {
                    stream.close();
                } catch (IOException cleanup) {
                    failure.addSuppressed(cleanup);
                }
            }
            throw failure;
        }
    }

    private InputStream getConstraintMappingResource(String mappingPath) {
        String resourcePath = ValidationResourcePaths.normalizeClasspathResource(mappingPath, "constraint mapping");
        InputStream inputStream = classLoader.getResourceAsStream(resourcePath);
        if (inputStream == null) {
            throw new ValidationException("Cannot read constraint mapping resource: " + mappingPath);
        }
        return inputStream;
    }

    @Override
    public Set<ValueExtractor<?>> getValueExtractors() {
        Set<ValueExtractor<?>> extractors = new LinkedHashSet<>(valueExtractors);
        if (!ignoreXmlConfiguration) {
            for (String valueExtractorClassName : bootstrapConfiguration().getValueExtractorClassNames()) {
                extractors.add(xmlInstance(valueExtractorClassName, ValueExtractor.class));
            }
        }
        return Set.copyOf(extractors);
    }

    @Override
    public ConstraintValidatorFactory getConstraintValidatorFactory() {
        if (constraintValidatorFactory != null) {
            return constraintValidatorFactory;
        }
        if (!ignoreXmlConfiguration && bootstrapConfiguration().getConstraintValidatorFactoryClassName() != null) {
            return xmlInstance(bootstrapConfiguration().getConstraintValidatorFactoryClassName(), ConstraintValidatorFactory.class);
        }
        return getDefaultConstraintValidatorFactory();
    }

    @Override
    public TraversableResolver getTraversableResolver() {
        if (traversableResolver != null) {
            return traversableResolver;
        }
        if (!ignoreXmlConfiguration && bootstrapConfiguration().getTraversableResolverClassName() != null) {
            return xmlInstance(bootstrapConfiguration().getTraversableResolverClassName(), TraversableResolver.class);
        }
        return getDefaultTraversableResolver();
    }

    @Override
    public ParameterNameProvider getParameterNameProvider() {
        if (parameterNameProvider != null) {
            return parameterNameProvider;
        }
        if (!ignoreXmlConfiguration && bootstrapConfiguration().getParameterNameProviderClassName() != null) {
            return xmlInstance(bootstrapConfiguration().getParameterNameProviderClassName(), ParameterNameProvider.class);
        }
        return getDefaultParameterNameProvider();
    }

    @Override
    public ClockProvider getClockProvider() {
        if (clockProvider != null) {
            return clockProvider;
        }
        if (!ignoreXmlConfiguration && bootstrapConfiguration().getClockProviderClassName() != null) {
            return xmlInstance(bootstrapConfiguration().getClockProviderClassName(), ClockProvider.class);
        }
        return getDefaultClockProvider();
    }

    @Override
    public Map<String, String> getProperties() {
        if (ignoreXmlConfiguration) {
            return Map.copyOf(properties);
        }
        Map<String, String> merged = new LinkedHashMap<>(bootstrapConfiguration().getProperties());
        merged.putAll(properties);
        return Map.copyOf(merged);
    }

    static ValidatorFactory buildValidatorFactory(ConfigurationState configurationState) {
        if (configurationState instanceof MicronautValidatorConfiguration configuration) {
            return configuration.buildValidatorFactory();
        }
        return buildValidatorFactoryInternal(configurationState);
    }

    private static ValidatorFactory buildValidatorFactoryInternal(ConfigurationState configurationState) {
        Map<String, Object> configurationProperties = new LinkedHashMap<>(configurationState.getProperties());
        ClassLoader loader = configurationState instanceof MicronautValidatorConfiguration configuration
            ? configuration.classLoader : ReflectionSupport.get().classLoader();
        ApplicationContext applicationContext = createBootstrapContext(configurationProperties, loader);
        try {
            return buildValidatorFactory(configurationState, loader, applicationContext);
        } catch (RuntimeException | Error e) {
            // the factory owns the context only once it is returned: a failure on the way closes it
            try {
                applicationContext.close();
            } catch (RuntimeException closing) {
                e.addSuppressed(closing);
            }
            throw e;
        }
    }

    private static ValidatorFactory buildValidatorFactory(ConfigurationState configurationState,
                                                          ClassLoader loader,
                                                          ApplicationContext applicationContext) {
        DefaultValidatorConfiguration validatorConfiguration = (DefaultValidatorConfiguration) applicationContext.getBean(ValidatorConfiguration.class);
        // a factory bootstrapped through the Jakarta API checks constraint definitions as the specification
        // has it, which the bean of an application only does when configured to
        validatorConfiguration.setStrictConstraintDefinitions(true);
        // the generated introspections of the application, supplemented by the reflection bridge of
        // micronaut-core for
        // the types without one: the validator reads them, the factory instantiates the constraint
        // validators through them
        validatorConfiguration.setReflectionSupport(ReflectionSupport.forClassLoader(loader));
        BeanIntrospector beanIntrospector = validatorConfiguration.getReflectionSupport()
            .supplemented(validatorConfiguration.getReflectionSupport().introspector());
        validatorConfiguration.setBeanIntrospector(beanIntrospector);
        // the constraint mappings decorate the introspector: a mapped bean is described by its introspection
        // with what the mapping declares, and the validator reads nothing else
        applyConstraintMappings(validatorConfiguration, configurationState.getMappingStreams());
        validatorConfiguration.constraintValidatorFactory(new DefaultInternalConstraintValidatorFactory(
            validatorConfiguration.getBeanIntrospector(), applicationContext, validatorConfiguration.getReflectionSupport()));
        if (shouldApplyMessageInterpolator(configurationState)) {
            validatorConfiguration.messageInterpolator(configurationState.getMessageInterpolator());
        }
        if (shouldApplyTraversableResolver(configurationState)) {
            validatorConfiguration.traversableResolver(configurationState.getTraversableResolver());
        }
        if (shouldApplyConstraintValidatorFactory(configurationState)) {
            validatorConfiguration.constraintValidatorFactory(configurationState.getConstraintValidatorFactory());
        }
        if (shouldApplyParameterNameProvider(configurationState)) {
            validatorConfiguration.parameterNameProvider(configurationState.getParameterNameProvider());
        }
        if (shouldApplyClockProvider(configurationState)) {
            validatorConfiguration.clockProvider(configurationState.getClockProvider());
        }
        // the executable validation the configuration declares, which a container intercepting methods reads
        validatorConfiguration.setBootstrapConfiguration(() -> configurationState instanceof Configuration<?> configuration
            && !configurationState.isIgnoreXmlConfiguration() ? configuration.getBootstrapConfiguration() : DefaultBootstrapConfiguration.empty());
        applyValueExtractors(configurationState, validatorConfiguration);
        return new BootstrapValidatorFactory(
            createValidator(validatorConfiguration),
            validatorConfiguration,
            applicationContext
        );
    }

    private static void applyValueExtractors(ConfigurationState configurationState,
                                             DefaultValidatorConfiguration validatorConfiguration) {
        if (configurationState instanceof MicronautValidatorConfiguration configuration) {
            configuration.applyValueExtractors(validatorConfiguration);
            return;
        }
        // the state of another bootstrap holds the extractors set on it only: the ones the service loader lists
        // are the provider's to add, below them
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        BootstrapServiceDiscovery.services(ValueExtractor.class, loader != null ? loader : MicronautValidatorConfiguration.class.getClassLoader())
            .forEach(validatorConfiguration::addValueExtractor);
        for (ValueExtractor<?> valueExtractor : configurationState.getValueExtractors()) {
            validatorConfiguration.replaceValueExtractor(valueExtractor);
        }
    }

    private void applyValueExtractors(DefaultValidatorConfiguration validatorConfiguration) {
        BootstrapServiceDiscovery.services(ValueExtractor.class, classLoader)
            .forEach(validatorConfiguration::addValueExtractor);
        if (!ignoreXmlConfiguration) {
            DefaultValidatorConfiguration xmlDuplicateCheck = new DefaultValidatorConfiguration();
            for (String valueExtractorClassName : bootstrapConfiguration().getValueExtractorClassNames()) {
                ValueExtractor<?> valueExtractor = xmlInstance(valueExtractorClassName, ValueExtractor.class);
                xmlDuplicateCheck.addValueExtractor(valueExtractor);
                validatorConfiguration.replaceValueExtractor(valueExtractor);
            }
        }
        for (ValueExtractor<?> valueExtractor : valueExtractors) {
            validatorConfiguration.replaceValueExtractor(valueExtractor);
        }
    }

    private static boolean shouldApplyMessageInterpolator(ConfigurationState configurationState) {
        return !(configurationState instanceof MicronautValidatorConfiguration configuration)
            || configuration.messageInterpolatorConfigured
            || configuration.hasXmlMessageInterpolator();
    }

    private static boolean shouldApplyTraversableResolver(ConfigurationState configurationState) {
        return !(configurationState instanceof MicronautValidatorConfiguration configuration)
            || configuration.traversableResolverConfigured
            || configuration.hasXmlTraversableResolver();
    }

    private static boolean shouldApplyConstraintValidatorFactory(ConfigurationState configurationState) {
        return !(configurationState instanceof MicronautValidatorConfiguration configuration)
            || configuration.constraintValidatorFactoryConfigured
            || configuration.hasXmlConstraintValidatorFactory();
    }

    private static boolean shouldApplyParameterNameProvider(ConfigurationState configurationState) {
        return !(configurationState instanceof MicronautValidatorConfiguration configuration)
            || configuration.parameterNameProviderConfigured
            || configuration.hasXmlParameterNameProvider();
    }

    private static boolean shouldApplyClockProvider(ConfigurationState configurationState) {
        return !(configurationState instanceof MicronautValidatorConfiguration configuration)
            || configuration.clockProviderConfigured
            || configuration.hasXmlClockProvider();
    }

    private boolean hasXmlMessageInterpolator() {
        return !ignoreXmlConfiguration && bootstrapConfiguration().getMessageInterpolatorClassName() != null;
    }

    private boolean hasXmlTraversableResolver() {
        return !ignoreXmlConfiguration && bootstrapConfiguration().getTraversableResolverClassName() != null;
    }

    private boolean hasXmlConstraintValidatorFactory() {
        return !ignoreXmlConfiguration && bootstrapConfiguration().getConstraintValidatorFactoryClassName() != null;
    }

    private boolean hasXmlParameterNameProvider() {
        return !ignoreXmlConfiguration && bootstrapConfiguration().getParameterNameProviderClassName() != null;
    }

    private boolean hasXmlClockProvider() {
        return !ignoreXmlConfiguration && bootstrapConfiguration().getClockProviderClassName() != null;
    }

    private Optional<ValidatorFactory> buildXmlDefaultProviderFactory() {
        String defaultProviderClassName = bootstrapConfiguration().getDefaultProviderClassName();
        if (defaultProviderClassName == null || MicronautValidationProvider.class.getName().equals(defaultProviderClassName)) {
            return Optional.empty();
        }
        for (ValidationProvider<?> provider : validationProviders()) {
            if (provider.getClass().getName().equals(defaultProviderClassName)) {
                return Optional.of(delegate(provider.createGenericConfiguration(new DefaultBootstrapState())).buildValidatorFactory());
            }
        }
        throw new ValidationException("Configured validation provider is not available: " + defaultProviderClassName);
    }

    /**
     * The configuration of the provider the XML names, given what was configured here: the other provider keeps
     * its own defaults for anything not configured.
     */
    private Configuration<?> delegate(Configuration<?> configuration) {
        if (ignoreXmlConfiguration) {
            configuration.ignoreXmlConfiguration();
        }
        if (messageInterpolatorConfigured && messageInterpolator != null) {
            configuration.messageInterpolator(messageInterpolator);
        }
        if (traversableResolverConfigured && traversableResolver != null) {
            configuration.traversableResolver(traversableResolver);
        }
        if (constraintValidatorFactoryConfigured && constraintValidatorFactory != null) {
            configuration.constraintValidatorFactory(constraintValidatorFactory);
        }
        if (parameterNameProviderConfigured && parameterNameProvider != null) {
            configuration.parameterNameProvider(parameterNameProvider);
        }
        if (clockProviderConfigured && clockProvider != null) {
            configuration.clockProvider(clockProvider);
        }
        for (ValueExtractor<?> extractor : valueExtractors) {
            configuration.addValueExtractor(extractor);
        }
        for (byte[] mapping : mappingStreams) {
            configuration.addMapping(new java.io.ByteArrayInputStream(mapping));
        }
        properties.forEach(configuration::addProperty);
        return configuration;
    }

    private List<ValidationProvider<?>> validationProviders() {
        if (bootstrapState != null && bootstrapState.getValidationProviderResolver() != null) {
            return bootstrapState.getValidationProviderResolver().getValidationProviders();
        }
        if (bootstrapState != null && bootstrapState.getDefaultValidationProviderResolver() != null) {
            return bootstrapState.getDefaultValidationProviderResolver().getValidationProviders();
        }
        List<ValidationProvider<?>> providers = new ArrayList<>();
        BootstrapServiceDiscovery.services(ValidationProvider.class, classLoader)
            .forEach(providers::add);
        return providers;
    }

    static Validator createValidator(ValidatorConfiguration validatorConfiguration) {
        return new DefaultValidator(validatorConfiguration);
    }

    /**
     * The generated introspections, supplemented by the reflection bridge of micronaut-core for the
     * types without one, unless the system property
     * {@code micronaut.validation.reflection.enabled} is {@code false}.
     *
     * @param beanIntrospector The introspector of the generated introspections
     * @return The introspector the validator reads
     */
    public static BeanIntrospector supplemented(BeanIntrospector beanIntrospector) {
        return ReflectionSupport.get().supplemented(beanIntrospector);
    }

    /**
     * @return Whether the types without a generated introspection are described reflectively
     */
    public static boolean isReflectionEnabled() {
        return ReflectionSupport.get().isReflectionEnabled();
    }

    static ApplicationContext createBootstrapContext(Map<String, Object> properties) {
        ClassLoader classLoader = Thread.currentThread().getContextClassLoader();
        if (classLoader == null) {
            classLoader = MicronautValidatorConfiguration.class.getClassLoader();
        }
        return createBootstrapContext(properties, classLoader);
    }

    private static ApplicationContext createBootstrapContext(Map<String, Object> properties, ClassLoader classLoader) {
        ApplicationContextBuilder builder = ApplicationContext.builder()
            .classLoader(classLoader)
            .beansPredicate(beanType -> isBootstrapPackage(beanType.getBeanType().getName()))
            .beanConfigurationsPredicate(beanConfiguration -> isBootstrapPackage(beanConfiguration.getPackage().getName()))
            .eventsEnabled(false)
            .eagerBeansEnabled(false)
            .deducePackage(false)
            .bootstrapEnvironment(false)
            .deduceEnvironment(false)
            .deduceCloudEnvironment(false)
            .enableDefaultPropertySources(false)
            .environmentPropertySource(false)
            .configImport(false)
            .allowEmptyProviders(true);
        if (!properties.isEmpty()) {
            builder.propertySources(PropertySource.of(
                BOOTSTRAP_PROPERTY_SOURCE,
                properties,
                PropertySource.PropertyConvention.JAVA_PROPERTIES,
                PropertySource.Origin.of(BOOTSTRAP_PROPERTY_SOURCE)
            ));
        }
        return builder.start();
    }

    private static boolean isBootstrapPackage(String name) {
        return BOOTSTRAP_PACKAGES.stream().anyMatch(name::startsWith);
    }

    private static void applyConstraintMappings(DefaultValidatorConfiguration validatorConfiguration, Set<InputStream> mappingStreams) {
        if (mappingStreams.isEmpty()) {
            return;
        }
        ConstraintMappingConfigurer configurer;
        try {
            configurer = BootstrapServiceDiscovery.mappingConfigurer(validatorConfiguration.getReflectionSupport().classLoader())
                .orElse(null);
        } catch (RuntimeException e) {
            // the specification has the streams closed when the factory cannot be created
            closeAll(mappingStreams, e);
            throw e;
        }
        if (configurer == null) {
            ValidationException failure =
                    new ValidationException(
                            "XML constraint mappings require micronaut-validation-xml");
            closeAll(mappingStreams, failure);
            throw failure;
        }
        configurer.configure(validatorConfiguration, mappingStreams);
    }

    private static void closeAll(Set<InputStream> streams, RuntimeException failure) {
        for (InputStream stream : streams) {
            try {
                stream.close();
            } catch (IOException e) {
                failure.addSuppressed(e);
            }
        }
    }

    private Optional<MessageInterpolator> createElMessageInterpolator() {
        return BootstrapServiceDiscovery.interpolators(classLoader)
                .stream()
                .map(provider -> provider.create(classLoader))
                .flatMap(Optional::stream)
                .findFirst();
    }

    /**
     * The instance of a class the XML configuration names, created on first use: every getter answers the same.
     */
    <T> T xmlInstance(String className, Class<T> type) {
        Object instance = xmlInstances.computeIfAbsent(type.getName() + ":" + className, key -> instantiate(className, type));
        return type.cast(instance);
    }

    private <T> T instantiate(String className, Class<T> type) {
        BeanIntrospector introspector = defaults.getBeanIntrospector();
        var introspection = introspector.findIntrospectedType(className)
                .flatMap(introspector::findIntrospection)
                .orElse(null);
        if (introspection != null && !type.isAssignableFrom(introspection.getBeanType())) {
            throw new ValidationException("Bootstrap class " + className + " is not a " + type.getName());
        }
        Object instance;
        try {
            // the type is checked before the class runs any code
            instance = introspection == null
                    ? defaults.getReflectionSupport().instantiate(className, classLoader, type)
                    : introspection.instantiate();
        } catch (ValidationException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new ValidationException("Cannot instantiate bootstrap class: " + className, e);
        }
        if (instance == null) {
            throw new ValidationException(
                    "No constructor is available for bootstrap class: " + className);
        }
        if (!type.isInstance(instance)) {
            throw new ValidationException("Bootstrap class " + className + " is not a " + type.getName());
        }
        return type.cast(instance);
    }

    private final class DefaultBootstrapState implements BootstrapState {

        @Override
        @Nullable
        public ValidationProviderResolver getValidationProviderResolver() {
            return bootstrapState == null ? null : bootstrapState.getValidationProviderResolver();
        }

        @Override
        @Nullable
        public ValidationProviderResolver getDefaultValidationProviderResolver() {
            return bootstrapState == null ? null : bootstrapState.getDefaultValidationProviderResolver();
        }
    }
}
