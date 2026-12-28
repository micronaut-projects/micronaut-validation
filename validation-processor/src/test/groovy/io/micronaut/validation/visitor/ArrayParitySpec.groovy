package io.micronaut.validation.visitor

import io.micronaut.annotation.processing.test.AbstractTypeElementSpec
import io.micronaut.context.ApplicationContext
import io.micronaut.core.type.Argument
import io.micronaut.inject.BeanDefinition
import io.micronaut.inject.ExecutableMethod
import io.micronaut.validation.annotation.ValidatedElement
import jakarta.validation.Constraint
import jakarta.validation.ConstraintViolationException
import jakarta.validation.Valid
import spock.lang.Shared

import java.nio.file.Files
import java.nio.file.Path

/**
 * Compiling {@link ParityContract} apart from an implementation, which reads it from its class file, keeps the same
 * constraints as compiling it with the implementation from its source.
 */
class ArrayParitySpec extends AbstractTypeElementSpec {

    private static final String CONTRACT_SOURCE = 'src/test/groovy/io/micronaut/validation/visitor/ParityContract.java'

    private static final List<List<Object>> CASES = [
            // method, arguments, the fragments of the message naming each violation, none when valid
            ['declared', [0], []],
            ['declared', [], ['declared.<return value>: size must be between 1']],
            ['acceptDeclared', [lists(0)], []],
            ['acceptDeclared', [lists()], ['acceptDeclared.lists: size must be between 1']],

            ['component', [], []],
            ['component', [1], []],
            ['component', [0], ['component.<return value>[0]']],
            ['acceptComponent', [lists(1)], []],
            ['acceptComponent', [lists(0)], ['acceptComponent.lists[0]']],

            ['identical', [1], []],
            ['identical', [0], ['identical.<return value>[0]']],
            ['identical', [], ['identical.<return value>: must not be empty']],
            ['acceptIdentical', [lists(1)], []],
            ['acceptIdentical', [lists(0)], ['acceptIdentical.lists[0]']],
            ['acceptIdentical', [lists()], ['acceptIdentical.lists: must not be empty']],

            ['different', [3, 3], []],
            ['different', [3], ['different.<return value>: size must be between 2']],
            ['different', [3, 1], ['different.<return value>[1]']],
            ['acceptDifferent', [lists(3, 3)], []],
            ['acceptDifferent', [lists(3)], ['acceptDifferent.lists: size must be between 2']],
            ['acceptDifferent', [lists(3, 1)], ['acceptDifferent.lists[1]']],

            ['reordered', [1], []],
            ['reordered', [3], ['reordered.<return value>[0]']],
            ['reordered', [1, 1, 1], ['reordered.<return value>: size must be between 1 and 2']],
            ['acceptReordered', [lists(1)], []],
            ['acceptReordered', [lists(3)], ['acceptReordered.lists[0]']],
            ['acceptReordered', [lists(1, 1, 1)], ['acceptReordered.lists: size must be between 1 and 2']],

            ['defaulted', [0], []],
            ['defaulted', [3], ['defaulted.<return value>[0]']],
            ['defaulted', [1, 1, 1], ['defaulted.<return value>: size must be between 0 and 2']],
            ['acceptDefaulted', [lists(0)], []],
            ['acceptDefaulted', [lists(3)], ['acceptDefaulted.lists[0]']],
            ['acceptDefaulted', [lists(1, 1, 1)], ['acceptDefaulted.lists: size must be between 0 and 2']],

            ['repeated', [1, 2], []],
            ['repeated', [3], ['repeated.<return value>[0]']],
            ['repeated', [], ['repeated.<return value>: size must be between 1']],
            ['repeated', [1, 1, 1], ['repeated.<return value>: size must be between 0 and 2']],
            ['acceptRepeated', [lists(1, 2)], []],
            ['acceptRepeated', [lists(3)], ['acceptRepeated.lists[0]']],
            ['acceptRepeated', [lists()], ['acceptRepeated.lists: size must be between 1']],
            ['acceptRepeated', [lists(1, 1, 1)], ['acceptRepeated.lists: size must be between 0 and 2']],

            ['reversed', [1, 2], []],
            ['reversed', [3], ['reversed.<return value>[0]']],
            ['reversed', [], ['reversed.<return value>: size must be between 1']],
            ['reversed', [1, 1, 1], ['reversed.<return value>: size must be between 0 and 2']],
            ['acceptReversed', [lists(1, 2)], []],
            ['acceptReversed', [lists(3)], ['acceptReversed.lists[0]']],
            ['acceptReversed', [lists()], ['acceptReversed.lists: size must be between 1']],
            ['acceptReversed', [lists(1, 1, 1)], ['acceptReversed.lists: size must be between 0 and 2']],

            ['rows', [['a'] as String[]], []],
            ['rows', [], ['rows.<return value>: must not be empty']],
            ['rows', [new String[0]], ['rows.<return value>[0]']],
            ['acceptRows', [[['a']] as String[][]], []],
            ['acceptRows', [new String[0][]], ['acceptRows.rows: must not be empty']],
            ['acceptRows', [[new String[0]] as String[][]], ['acceptRows.rows[0]']],

            ['objectRows', [['a'] as String[]], []],
            ['objectRows', [new String[0]], ['objectRows.<return value>[0]']],
            ['objectArrays', [new String[0]], []],
            ['objectArrays', [], ['objectArrays.<return value>: must not be empty']],
            ['objectArrays', [[null] as String[][]], ['objectArrays.<return value>[0]']],
    ]

    @Shared
    Map<String, ApplicationContext> contexts = [:]

    void cleanupSpec() {
        contexts.values()*.close()
    }

    void "test the #mode interface: #method#arguments"() {
        given:
        def bean = bean(mode)

        when:
        ConstraintViolationException e = null
        try {
            bean."$method"(*arguments)
        } catch (ConstraintViolationException ex) {
            e = ex
        }

        then:
        fragments.isEmpty() ? e == null : e != null
        e == null || e.constraintViolations.size() == fragments.size()
        fragments.every { e.message.contains(it) }

        where:
        [mode, testCase] << [['source', 'compiled'], CASES].combinations()
        method = testCase[0]
        arguments = testCase[1]
        fragments = testCase[2]
    }

    void "test the #method of the compiled interface has the constraints of the source interface"() {
        expect:
        describe(executableMethod('compiled', method)) == describe(executableMethod('source', method))

        where:
        method << ParityContract.declaredMethods*.name.sort()
    }

    void "test an implementation cascades into the elements of the arrays the #mode interface declares @Valid"() {
        given:
        def people = executableMethod(mode, 'people').returnType.asArgument()
        def acceptPeople = executableMethod(mode, 'acceptPeople').arguments[0]

        expect: 'the arrays are validated, which the validator cascades into for @Valid'
        [people, acceptPeople].every {
            it.annotationMetadata.hasStereotype(Valid) && it.annotationMetadata.hasAnnotation(ValidatedElement)
        }

        where:
        mode << ['source', 'compiled']
    }

    /**
     * The constraints, {@code @Valid} and {@code ValidatedElement} of a method's return type and parameters, and of
     * their components and type arguments, each with its members and their defaults.
     */
    private static List<String> describe(ExecutableMethod<?, ?> method) {
        return [describe(method.returnType.asArgument())] + method.arguments.collect { describe(it) }
    }

    private static String describe(Argument<?> argument) {
        def metadata = argument.annotationMetadata
        List<String> names = (metadata.getAnnotationNamesByStereotype(Constraint) + metadata.getAnnotationNamesByStereotype(Valid)).unique()
        if (metadata.hasAnnotation(ValidatedElement)) {
            names << ValidatedElement.name
        }
        String description = names.sort().collect { name ->
            name + metadata.getAnnotationValuesByName(name).collect { value ->
                Map<String, Object> members = new TreeMap<>()
                (value.defaultValues ?: [:]).each { member, memberValue -> members[member.toString()] = memberValue instanceof Object[] ? memberValue.toList() : memberValue }
                value.values.each { member, memberValue -> members[member.toString()] = memberValue instanceof Object[] ? memberValue.toList() : memberValue }
                members.toString()
            }.sort()
        }.join(' ')
        if (argument.type.isArray()) {
            description += ' [' + describe(argument.componentType()) + ']'
        }
        def typeParameters = argument.typeParameters.collect { describe(it) }
        return typeParameters ? description + ' <' + typeParameters.join(', ') + '>' : description
    }

    private ExecutableMethod<?, ?> executableMethod(String mode, String name) {
        ApplicationContext context = contexts.computeIfAbsent(mode) { buildParityContext(it) }
        BeanDefinition<?> definition = context.getBeanDefinition(context.classLoader.loadClass("test.${mode}.ParityBean"))
        return definition.executableMethods.find { it.methodName == name }
    }

    private Object bean(String mode) {
        ApplicationContext context = contexts.computeIfAbsent(mode) { buildParityContext(it) }
        return context.getBean(context.classLoader.loadClass("test.${mode}.ParityBean"))
    }

    private ApplicationContext buildParityContext(String mode) {
        String pkg = "test.${mode}"
        JavaFiles files = new JavaFiles()
        String contract = 'io.micronaut.validation.visitor.ParityContract'
        if (mode == 'source') {
            String source = Files.readString(Path.of(CONTRACT_SOURCE))
                    .replace('package io.micronaut.validation.visitor;', "package ${pkg};\n\nimport io.micronaut.validation.visitor.ParityPerson;")
            files.add("${pkg}.ParityContract", source)
            contract = "${pkg}.ParityContract"
        }
        files.add("${pkg}.ParityPersonIntrospection", """
package ${pkg};

@io.micronaut.core.annotation.Introspected(classes = io.micronaut.validation.visitor.ParityPerson.class)
class ParityPersonIntrospection {
}
""")
        files.add("${pkg}.ParityBean", """
package ${pkg};

import io.micronaut.validation.visitor.ParityPerson;
import java.util.Collections;
import java.util.List;

@jakarta.inject.Singleton
public class ParityBean implements ${contract} {

    @Override
    public List<String>[] declared(int... sizes) {
        return lists(sizes);
    }

    @Override
    public void acceptDeclared(List<String>[] lists) {
    }

    @Override
    public List<String>[] component(int... sizes) {
        return lists(sizes);
    }

    @Override
    public void acceptComponent(List<String>[] lists) {
    }

    @Override
    public List<String>[] identical(int... sizes) {
        return lists(sizes);
    }

    @Override
    public void acceptIdentical(List<String>[] lists) {
    }

    @Override
    public List<String>[] different(int... sizes) {
        return lists(sizes);
    }

    @Override
    public void acceptDifferent(List<String>[] lists) {
    }

    @Override
    public List<String>[] reordered(int... sizes) {
        return lists(sizes);
    }

    @Override
    public void acceptReordered(List<String>[] lists) {
    }

    @Override
    public List<String>[] defaulted(int... sizes) {
        return lists(sizes);
    }

    @Override
    public void acceptDefaulted(List<String>[] lists) {
    }

    @Override
    public List<String>[] repeated(int... sizes) {
        return lists(sizes);
    }

    @Override
    public void acceptRepeated(List<String>[] lists) {
    }

    @Override
    public List<String>[] reversed(int... sizes) {
        return lists(sizes);
    }

    @Override
    public void acceptReversed(List<String>[] lists) {
    }

    @Override
    public ParityPerson[] people(String... names) {
        ParityPerson[] people = new ParityPerson[names.length];
        for (int i = 0; i < names.length; i++) {
            people[i] = new ParityPerson(names[i]);
        }
        return people;
    }

    @Override
    public void acceptPeople(ParityPerson[] people) {
    }

    @Override
    public String[][] rows(String[]... rows) {
        return rows;
    }

    @Override
    public void acceptRows(String[][] rows) {
    }

    @Override
    public String[][] objectRows(String[]... rows) {
        return rows;
    }

    @Override
    public String[][] objectArrays(String[]... rows) {
        return rows;
    }

    @SuppressWarnings("unchecked")
    private static List<String>[] lists(int... sizes) {
        List<String>[] lists = new List[sizes.length];
        for (int i = 0; i < sizes.length; i++) {
            lists[i] = Collections.nCopies(sizes[i], "a");
        }
        return lists;
    }
}
""")
        return buildContext(files, true)
    }

    private static List<String>[] lists(int... sizes) {
        return sizes.collect { Collections.nCopies(it, 'a') } as List[]
    }
}
