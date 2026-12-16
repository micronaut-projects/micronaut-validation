package io.micronaut.validation.validator.reload

import io.micronaut.context.ApplicationContext
import io.micronaut.context.RuntimeBeanDefinition
import io.micronaut.context.reload.ClassChange
import io.micronaut.context.reload.ClassChangeEvent
import io.micronaut.context.reload.ReloadStrategy
import io.micronaut.core.type.Argument
import io.micronaut.validation.ValidatingInterceptor
import io.micronaut.validation.validator.Validator
import io.micronaut.validation.validator.constraints.ConstraintValidator
import io.micronaut.validation.validator.constraints.ConstraintValidatorRegistry
import io.micronaut.validation.validator.constraints.InternalConstraintValidatorFactory
import io.micronaut.validation.validator.extractors.ValueExtractorRegistry
import jakarta.validation.UnexpectedTypeException
import jakarta.validation.ValidatorFactory
import jakarta.validation.valueextraction.ValueExtractor
import org.codehaus.groovy.control.CompilationUnit
import org.codehaus.groovy.control.Phases
import spock.lang.Specification

import java.util.function.Supplier

class ValidationReloadSpec extends Specification {

    private static final String RELOADER = 'io.micronaut.validation.validator.DevelopmentValidationReloader'

    void "in development mode a validator and an extractor registered at runtime are used by the next validation"() {
        given:
        ApplicationContext context = ApplicationContext.builder()
            .properties('micronaut.dev.enabled': true)
            .beanDependencyTrackingEnabled(true)
            .start()
        Validator validator = context.getBean(Validator)
        ValueExtractorRegistry extractors = context.getBean(ValueExtractorRegistry)
        ValidatorFactory validatorFactory = context.getBean(ValidatorFactory)
        ValidatingInterceptor interceptor = context.getBean(ValidatingInterceptor)

        expect: 'the reloader exists only in development mode'
        context.containsBean(reloader())
        extractors.findValueExtractors(ReloadBox).isEmpty()

        when: 'there is no validator for the constraint yet, and the registry caches that answer'
        validator.validate(new ReloadCounter(2))

        then:
        thrown(UnexpectedTypeException)

        when: 'only a constraint validator is registered'
        def registeredValidator = registerValidator(context)
        Validator fresh = context.getBean(Validator)

        then: 'the validator and what it is built from were recreated, and read the new definition'
        !fresh.is(validator)
        !context.getBean(ValueExtractorRegistry).is(extractors)
        !context.getBean(ValidatorFactory).is(validatorFactory)
        !context.getBean(ValidatingInterceptor).is(interceptor)
        context.getBean(ValidatorFactory).validator.is(fresh)
        fresh.validate(new ReloadCounter(2))*.propertyPath*.toString() == ['count']
        fresh.validate(new ReloadCounter(3)).isEmpty()
        context.getBean(ConstraintValidatorRegistry).findConstraintValidator(ReloadOdd, Integer).get().is(registeredValidator)

        when: 'the extractor registry of the new generation caches that there is no extractor yet, and only an extractor is registered'
        ValueExtractorRegistry warmedExtractors = context.getBean(ValueExtractorRegistry)
        Validator beforeExtractor = context.getBean(Validator)
        ValidatingInterceptor interceptorBeforeExtractor = context.getBean(ValidatingInterceptor)
        boolean noExtractorYet = warmedExtractors.findValueExtractors(ReloadBox).isEmpty()
        def registeredExtractor = registerExtractor(context)

        then: 'the registries and the validator were recreated again, and the new registry reads the extractor'
        noExtractorYet
        !context.getBean(ValueExtractorRegistry).is(warmedExtractors)
        !context.getBean(Validator).is(beforeExtractor)
        !context.getBean(ValidatingInterceptor).is(interceptorBeforeExtractor)
        context.getBean(ValueExtractorRegistry).findValueExtractors(ReloadBox)*.valueExtractor() == [registeredExtractor]
        context.getBean(ConstraintValidatorRegistry).findConstraintValidator(ReloadOdd, Integer).get().is(registeredValidator)

        and: 'the group sequences and the validators of the constraints still resolve'
        context.getBean(Validator).validate(new ReloadBook("Dune", 41), ReloadOrdered)*.propertyPath*.toString() == ['title']
        context.getBean(Validator).validate(new ReloadBook("Dun", 41), ReloadOrdered)*.propertyPath*.toString() == ['pages']

        and: 'the retired ones are left as they were: nothing on their path changed'
        extractors.findValueExtractors(ReloadBox).isEmpty()
        warmedExtractors.findValueExtractors(ReloadBox).isEmpty()

        cleanup:
        context.close()
    }

    void "in development mode a context that does not track bean dependencies keeps the validation beans, rather than replace them under the beans that received them"() {
        given:
        ApplicationContext context = ApplicationContext.builder()
            .properties('micronaut.dev.enabled': true)
            .beanDependencyTrackingEnabled(false)
            .start()
        Validator validator = context.getBean(Validator)
        ValueExtractorRegistry extractors = context.getBean(ValueExtractorRegistry)
        ValidatorFactory validatorFactory = context.getBean(ValidatorFactory)
        ValidatingInterceptor interceptor = context.getBean(ValidatingInterceptor)

        expect:
        context.containsBean(reloader())

        when:
        register(context)

        then: 'nothing is recreated: the change is read after a restart'
        context.getBean(Validator).is(validator)
        context.getBean(ValueExtractorRegistry).is(extractors)
        context.getBean(ValidatorFactory).is(validatorFactory)
        context.getBean(ValidatingInterceptor).is(interceptor)
        extractors.findValueExtractors(ReloadBox).isEmpty()

        cleanup:
        context.close()
    }

    void "a bean that received the validator is recreated on top of the new one through the dependency graph"() {
        given:
        ApplicationContext context = ApplicationContext.builder()
            .properties('micronaut.dev.enabled': true, 'validation.reload.holder': true)
            .beanDependencyTrackingEnabled(true)
            .start()
        ReloadValidatorHolder holder = context.getBean(ReloadValidatorHolder)

        when:
        holder.validator.validate(new ReloadCounter(2))

        then:
        thrown(UnexpectedTypeException)

        when:
        register(context)
        ReloadValidatorHolder recreated = context.getBean(ReloadValidatorHolder)

        then: 'the holder was destroyed with the validator it received, and the next one gets the new validator'
        !recreated.is(holder)
        recreated.validator.is(context.getBean(Validator))
        recreated.validator.validate(new ReloadCounter(2))*.propertyPath*.toString() == ['count']

        cleanup:
        context.close()
    }

    void "a class change applied in place that retires a loader or redefines a validated type recreates the validator, and a restart or an unrelated redefinition does not"() {
        given:
        ApplicationContext context = ApplicationContext.builder()
            .properties('micronaut.dev.enabled': true)
            .beanDependencyTrackingEnabled(true)
            .start()
        Validator validator = context.getBean(Validator)
        def factory = context.getBean(InternalConstraintValidatorFactory)
        ValidatingInterceptor interceptor = context.getBean(ValidatingInterceptor)
        validator.validate(new ReloadBook("Dune", 41), ReloadOrdered)

        when: 'the application restarts: the new context has a new validator'
        context.publishEvent(classChange([ReloadBook.classLoader] as Set, [], ReloadStrategy.RESTART))

        then:
        context.getBean(Validator).is(validator)
        context.getBean(InternalConstraintValidatorFactory).is(factory)
        context.getBean(ValidatingInterceptor).is(interceptor)

        when: 'a class that is not validated is redefined in place, which retires no loader'
        context.publishEvent(classChange([] as Set, [new ClassChange(ValidationReloadSpec.name, ClassChange.Kind.MODIFIED)], ReloadStrategy.RELOAD))

        then:
        context.getBean(Validator).is(validator)

        when: 'a validated type is redefined in place'
        context.publishEvent(classChange([] as Set, [new ClassChange(ReloadBook.name, ClassChange.Kind.MODIFIED)], ReloadStrategy.RELOAD))
        Validator afterRedefinition = context.getBean(Validator)

        then:
        !afterRedefinition.is(validator)

        when: 'a group whose sequence was resolved is redefined in place, its class the same'
        Validator beforeGroup = context.getBean(Validator)
        beforeGroup.validate(new ReloadBook("Dune", 41), ReloadOrdered)
        context.publishEvent(classChange([] as Set, [new ClassChange(ReloadOrdered.name, ClassChange.Kind.MODIFIED)], ReloadStrategy.RELOAD))
        Validator afterGroup = context.getBean(Validator)

        then: 'the new validator resolves the sequence again, rather than read the one the old validator resolved for the class'
        !afterGroup.is(beforeGroup)
        beforeGroup.@groupSequences.get(ReloadOrdered).get() == [jakarta.validation.groups.Default, ReloadChecks]
        afterGroup.@groupSequences.get(ReloadOrdered).get() == null
        afterGroup.validate(new ReloadBook("Dun", 41), ReloadOrdered)*.propertyPath*.toString() == ['pages']
        afterGroup.@groupSequences.get(ReloadOrdered).get() == [jakarta.validation.groups.Default, ReloadChecks]

        when: 'a bean that validates its methods is redefined in place'
        ValidatingInterceptor beforeService = context.getBean(ValidatingInterceptor)
        context.getBean(ReloadService).name()
        context.publishEvent(classChange([] as Set, [new ClassChange(ReloadService.name, ClassChange.Kind.MODIFIED)], ReloadStrategy.RELOAD))

        then: 'the interceptor, which caches what it decided for each method, is replaced'
        !context.getBean(ValidatingInterceptor).is(beforeService)
        context.getBean(ReloadService).name() == 'reload'

        when: 'a class whose methods constrain only the type arguments of their parameters and return value is redefined in place'
        ValidatingInterceptor beforeNames = context.getBean(ValidatingInterceptor)
        context.publishEvent(classChange([] as Set, [new ClassChange(ReloadNames.name, ClassChange.Kind.MODIFIED)], ReloadStrategy.RELOAD))

        then:
        !context.getBean(ValidatingInterceptor).is(beforeNames)

        when: 'a reload retires the loader of the test classes'
        Validator beforeRetirement = context.getBean(Validator)
        def factoryBeforeRetirement = context.getBean(InternalConstraintValidatorFactory)
        ValidatingInterceptor interceptorBeforeRetirement = context.getBean(ValidatingInterceptor)
        context.publishEvent(classChange([ReloadBook.classLoader] as Set, [], ReloadStrategy.RELOAD))
        Validator afterRetirement = context.getBean(Validator)

        then: 'the validator, the constraint validator factory and the interceptor, which cache by class, method and metadata, are replaced'
        !afterRetirement.is(beforeRetirement)
        !context.getBean(InternalConstraintValidatorFactory).is(factoryBeforeRetirement)
        !context.getBean(ValidatingInterceptor).is(interceptorBeforeRetirement)

        and: 'validation resolves everything again'
        afterRetirement.validate(new ReloadBook("Dune", 41), ReloadOrdered)*.propertyPath*.toString() == ['title']
        afterRetirement.validate(new ReloadBook("Dun", 41), ReloadOrdered)*.propertyPath*.toString() == ['pages']

        cleanup:
        context.close()
    }

    void "a class change applied in place that removes the last constraint, @Validated or @GroupSequence of a class recreates the validator, as the class it replaces was validated"() {
        given:
        ApplicationContext context = ApplicationContext.builder()
            .properties('micronaut.dev.enabled': true)
            .beanDependencyTrackingEnabled(true)
            .start()
        Validator validator = context.getBean(Validator)
        validator.validate(new ReloadBook("Dune", 41), ReloadOrdered)
        context.getBean(ReloadService).name()
        // the new generation's classes of the same names, edited down to nothing validation reads
        ClassLoader edited = editedLoader(
            "package ${ReloadBook.package.name}; class ReloadBook { String title; Integer pages }",
            "package ${ReloadOrdered.package.name}; interface ReloadOrdered {}",
            "package ${ReloadService.package.name}; class ReloadService { String name() { 'reload' } }"
        )

        expect: 'none of them looks validated any more'
        [ReloadBook, ReloadOrdered, ReloadService].every { type ->
            Class<?> replacement = Class.forName(type.name, false, edited)
            !replacement.is(type) && replacement.annotations.length == 0
                && replacement.declaredMethods.every { method -> method.annotations.every { !it.annotationType().name.startsWith('jakarta.') } }
        }

        when: 'the constraints of a validated type are removed in place'
        context.publishEvent(editedChange(edited, ReloadBook))
        Validator afterBook = context.getBean(Validator)

        then:
        !afterBook.is(validator)

        when: 'the group sequence of a group is removed in place'
        context.publishEvent(editedChange(edited, ReloadOrdered))
        Validator afterGroup = context.getBean(Validator)

        then:
        !afterGroup.is(afterBook)

        when: 'the method constraints of a bean are removed in place'
        ValidatingInterceptor beforeService = context.getBean(ValidatingInterceptor)
        context.publishEvent(editedChange(edited, ReloadService))

        then: 'the interceptor, which caches what it decided for each method, is replaced'
        !context.getBean(ValidatingInterceptor).is(beforeService)
        !context.getBean(Validator).is(afterGroup)

        cleanup:
        context.close()
    }

    void "a class change applied in place whose signatures name a type the new loader cannot load recreates the validator, as what it validates is unknown"() {
        given:
        ApplicationContext context = ApplicationContext.builder()
            .properties('micronaut.dev.enabled': true)
            .beanDependencyTrackingEnabled(true)
            .start()
        context.getBean(Validator).validate(new ReloadBook("Dune", 41), ReloadOrdered)
        String catalog = "${ReloadBook.package.name}.ReloadCatalog"
        String optional = "${ReloadBook.package.name}.ReloadOptionalDependency"
        // the new generation's class returns List<ReloadOptionalDependency>, a type absent from the loader that holds it
        ClassLoader edited = editedLoaderWithout(optional,
            "package ${ReloadBook.package.name}; class ReloadOptionalDependency {}",
            "package ${ReloadBook.package.name}; class ReloadCatalog { List<ReloadOptionalDependency> dependencies() { [] } }"
        )
        Class<?> changed = Class.forName(catalog, false, edited)

        when: 'the class loads, but the signature of its method does not resolve'
        changed.getDeclaredMethod('dependencies').genericReturnType

        then:
        TypeNotPresentException e = thrown()
        e.typeName() == optional

        when: 'it is redefined in place'
        Validator beforeChange = context.getBean(Validator)
        context.publishEvent(new ClassChangeEvent(ValidationReloadSpec, [] as Set, edited, [new ClassChange(catalog, ClassChange.Kind.MODIFIED)], ReloadStrategy.RELOAD))

        then: 'the validator fetched just before it is replaced'
        !context.getBean(Validator).is(beforeChange)

        cleanup:
        context.close()
    }

    void "a class change applied in place evaluates no bean condition, so a bean whose dependency is registered afterwards is still enabled"() {
        given:
        ApplicationContext context = ApplicationContext.builder()
            .properties('micronaut.dev.enabled': true)
            .beanDependencyTrackingEnabled(true)
            .start()
        context.getBean(Validator)

        when: 'a class that is not validated is redefined in place, which the reloader checks against the bean definitions'
        context.publishEvent(classChange([] as Set, [new ClassChange(ValidationReloadSpec.name, ClassChange.Kind.MODIFIED)], ReloadStrategy.RELOAD))

        and: 'the bean a condition waits for is registered afterwards'
        context.registerBeanDefinition(RuntimeBeanDefinition.builder(ReloadLateDependency, (Supplier<ReloadLateDependency>) { new ReloadLateDependency() }).build())

        then: 'the condition is evaluated now, with the dependency registered'
        context.containsBean(ReloadLateBean)
        context.getBean(ReloadLateBean) != null

        cleanup:
        context.close()
    }

    void "outside development mode there is no reloader and the validation beans read the definitions once, as they always have"() {
        given:
        ApplicationContext context = ApplicationContext.run()
        Validator validator = context.getBean(Validator)
        ConstraintValidatorRegistry validators = context.getBean(ConstraintValidatorRegistry)
        ValueExtractorRegistry extractors = context.getBean(ValueExtractorRegistry)
        ValidatingInterceptor interceptor = context.getBean(ValidatingInterceptor)

        expect:
        !context.containsBean(reloader())
        validators.findConstraintValidator(ReloadOdd, Integer).filter { it != ConstraintValidator.VALID }.isEmpty()
        extractors.findValueExtractors(ReloadBox).isEmpty()

        when:
        register(context)
        context.publishEvent(classChange([ReloadBook.classLoader] as Set, [], ReloadStrategy.RELOAD))

        then:
        context.getBean(Validator).is(validator)
        context.getBean(ConstraintValidatorRegistry).is(validators)
        context.getBean(ValueExtractorRegistry).is(extractors)
        context.getBean(ValidatingInterceptor).is(interceptor)
        validators.findConstraintValidator(ReloadOdd, Integer).filter { it != ConstraintValidator.VALID }.isEmpty()
        extractors.findValueExtractors(ReloadBox).isEmpty()

        cleanup:
        context.close()
    }

    private static Class<?> reloader() {
        return Class.forName(RELOADER)
    }

    private static Map<String, Object> register(ApplicationContext context) {
        def validator = registerValidator(context)
        def extractor = registerExtractor(context)
        return [validator: validator, extractor: extractor]
    }

    private static ConstraintValidator<ReloadOdd, Integer> registerValidator(ApplicationContext context) {
        ConstraintValidator<ReloadOdd, Integer> validator = { value, annotation, ctx -> value == null || value % 2 == 1 } as ConstraintValidator<ReloadOdd, Integer>
        context.registerBeanDefinition(RuntimeBeanDefinition.builder(ConstraintValidator, (Supplier<ConstraintValidator>) { validator })
            .typeArguments(Argument.of(ReloadOdd), Argument.of(Integer))
            .build())
        return validator
    }

    private static ValueExtractor<ReloadBox> registerExtractor(ApplicationContext context) {
        ValueExtractor<ReloadBox> extractor = { box, receiver -> receiver.value(null, box.value) } as ValueExtractor<ReloadBox>
        context.registerBeanDefinition(RuntimeBeanDefinition.builder(ValueExtractor, (Supplier<ValueExtractor>) { extractor })
            .typeArguments(Argument.of(ReloadBox, Argument.OBJECT_ARGUMENT))
            .build())
        return extractor
    }

    private static ClassLoader editedLoader(String... sources) {
        GroovyClassLoader loader = new GroovyClassLoader(ValidationReloadSpec.classLoader)
        sources.each { loader.parseClass(it) }
        return loader
    }

    /**
     * A loader of the classes compiled from the sources, except the hidden one: a class that names it loads,
     * while a signature that names it no longer resolves.
     */
    private static ClassLoader editedLoaderWithout(String hidden, String... sources) {
        CompilationUnit unit = new CompilationUnit(new GroovyClassLoader(ValidationReloadSpec.classLoader))
        sources.eachWithIndex { String source, int i -> unit.addSource("Edited${i}.groovy", source) }
        unit.compile(Phases.CLASS_GENERATION)
        GroovyClassLoader loader = new GroovyClassLoader(ValidationReloadSpec.classLoader)
        unit.classes.findAll { it.name != hidden }.each { loader.defineClass(it.name, it.bytes) }
        return loader
    }

    private static ClassChangeEvent editedChange(ClassLoader edited, Class<?> type) {
        return new ClassChangeEvent(ValidationReloadSpec, [] as Set, edited, [new ClassChange(type.name, ClassChange.Kind.MODIFIED)], ReloadStrategy.RELOAD)
    }

    private static ClassChangeEvent classChange(Set<ClassLoader> retired, List<ClassChange> changes, ReloadStrategy strategy) {
        return new ClassChangeEvent(ValidationReloadSpec, retired, ReloadBook.classLoader, changes, strategy)
    }
}
