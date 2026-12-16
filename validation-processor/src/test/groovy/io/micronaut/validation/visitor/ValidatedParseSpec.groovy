package io.micronaut.validation.visitor

import io.micronaut.annotation.processing.test.AbstractTypeElementSpec
import io.micronaut.inject.BeanDefinition
import jakarta.validation.constraints.NotEmpty
import jakarta.validation.constraints.Size
import io.micronaut.inject.writer.BeanDefinitionVisitor

import java.time.LocalDate

class ValidatedParseSpec extends AbstractTypeElementSpec {
    final static String VALIDATED_ANN = "io.micronaut.validation.Validated"

    void "test constraints on beans make them @Validated"() {
        given:
        def definition = buildBeanDefinition('test.Test','''
package test;

@jakarta.inject.Singleton
class Test {

    @io.micronaut.context.annotation.Executable
    public void setName(@jakarta.validation.constraints.NotBlank String name) {

    }

    @io.micronaut.context.annotation.Executable
    public void setName2(@jakarta.validation.Valid String name) {

    }
}
''')

        expect:
        definition != null
        definition.findMethod("setName", String).get().hasStereotype(VALIDATED_ANN)
    }

    void "test constraints on a declarative client makes it @Validated"() {
        given:
        def definition = buildBeanDefinition('test.ExchangeRates' + BeanDefinitionVisitor.PROXY_SUFFIX,'''
package test;

import io.micronaut.http.annotation.Get;
import io.micronaut.http.client.annotation.Client;

import jakarta.validation.constraints.PastOrPresent;
import java.time.LocalDate;

@Client("https://exchangeratesapi.io")
interface ExchangeRates {

    @Get("{date}")
    String rate(@PastOrPresent LocalDate date);
}
''')

        expect:
        definition.findMethod("rate", LocalDate).get().hasStereotype(VALIDATED_ANN)
    }

    void "test constraints on generic parameters make method @Validated"() {
        given:
        def definition = buildBeanDefinition('test.Test','''
package test;

import java.util.List;
import jakarta.validation.constraints.NotBlank;

@jakarta.inject.Singleton
class Test {
    @io.micronaut.context.annotation.Executable
    public void setList(List<@NotBlank String> list) {

    }
}
''')
        when:
        def method = definition.getRequiredMethod("setList", List<String>)

        then:
        method.hasStereotype(VALIDATED_ANN)
        method.arguments.size() == 1
        method.arguments[0].annotationMetadata.hasAnnotation("io.micronaut.validation.annotation.ValidatedElement")
    }

    void "test constraints on a controller operation make method @Validated"() {
        given:
        def definition = buildBeanDefinition('test.Test', '''
package test;

import java.util.List;
import jakarta.validation.Valid;

import io.micronaut.core.annotation.Introspected;
import io.micronaut.http.annotation.Body;
import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Post;

@Controller()
class Test {
    @Post("/pojos")
    public List<Pojo> pojos(@Body List<@Valid Pojo> pojos) {
        return pojos;
    }

    @Introspected
    public record Pojo() {}
}
''')
        var method = definition.findPossibleMethods("pojos").findFirst()

        expect:
        method.isPresent()
        method.get().hasStereotype(VALIDATED_ANN)
    }

    void "test constraints on return value generic parameters make method @Validated"() {
        given:
        def definition = buildBeanDefinition('test.Test','''
package test;

import java.util.List;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import io.micronaut.context.annotation.Executable;

@jakarta.inject.Singleton
class Test {

    @Executable
    public @Min(value=10) Integer getValue() {
        return 1;
    }

    @Executable
    public List<@NotNull String> getStrings() {
        return null;
    }
}
''')
        var method = definition.findMethod("getValue")

        expect:
        method.isPresent()
        method.get().hasStereotype(VALIDATED_ANN)

        when:
        var method2 = definition.findMethod("getStrings")

        then:
        method2.isPresent()
        method2.get().hasStereotype(VALIDATED_ANN)
    }

    void "test constraints on reactive return value make method @Validated"() {
        given:
        def definition = buildBeanDefinition('test.Test','''
package test;

import jakarta.validation.constraints.NotBlank;
import io.micronaut.context.annotation.Executable;
import reactor.core.publisher.Mono;

@jakarta.inject.Singleton
class Test {

    @Executable
    public Mono<@NotBlank String> getMono() {
        return Mono.fromCallable(() -> "");
    }
}
''')
        var method = definition.findMethod("getMono")

        expect:
        method.isPresent()
        method.get().hasStereotype(VALIDATED_ANN)
    }

    void "test @Valid and a constraint written before an array return type cascade to the array"() {
        given:
        def definition = buildBeanDefinition('test.Test','''
package test;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import io.micronaut.context.annotation.Executable;

@jakarta.inject.Singleton
class Test {

    @Executable
    @Valid
    public Test[] getTests() {
        return null;
    }

    @Executable
    @Valid
    public Test[][] getTestMatrix() {
        return null;
    }

    @Executable
    public @NotEmpty String[] getNames() {
        return null;
    }

    @Executable
    public String[] @NotEmpty [] getNameRows() {
        return null;
    }
}
''')

        expect: 'the annotation, which javac puts on the component type or a dimension, marks the array for validation'
        ['getTests', 'getTestMatrix', 'getNames', 'getNameRows'].every { name ->
            def method = definition.findMethod(name).get()
            method.hasStereotype(VALIDATED_ANN)
                && method.returnType.asArgument().annotationMetadata.hasAnnotation("io.micronaut.validation.annotation.ValidatedElement")
        }
    }

    void "test the processor marks the array components validated as elements, not a component javac copied a declaration annotation to"() {
        given:
        def definition = buildBeanDefinition('test.Test','''
package test;

import java.util.List;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import io.micronaut.context.annotation.Executable;

@jakarta.inject.Singleton
class Test {

    @Executable
    public @NotEmpty String[] getNames() {
        return null;
    }

    @Executable
    public String[][] @NotEmpty [] getPlaneRows() {
        return null;
    }

    @Executable
    public @NotEmpty String[] @NotEmpty [] getNameRows() {
        return null;
    }

    @Executable
    public List<@Size(min = 2) String @Size(min = 1) []> getSizedNames() {
        return null;
    }

    @Executable
    public void setNames(@NotEmpty String[] names, String[][] @NotEmpty [] planeRows) {
    }
}
''')
        def validated = { argument -> argument?.annotationMetadata?.hasAnnotation("io.micronaut.validation.annotation.ValidatedElement") }
        def names = definition.findMethod('getNames').get().returnType.asArgument()
        def planeRows = definition.findMethod('getPlaneRows').get().returnType.asArgument()
        def nameRows = definition.findMethod('getNameRows').get().returnType.asArgument()
        def sizedNames = definition.findMethod('getSizedNames').get().returnType.asArgument().typeParameters[0]
        def parameters = definition.findMethod('setNames', String[], String[][][]).get().arguments

        expect: 'the copy of the declaration annotation on String is not marked'
        validated(names)
        !validated(names.componentType())

        and: 'the dimension without annotations is marked down to the constrained one'
        validated(planeRows.componentType())
        validated(planeRows.componentType().componentType())
        !validated(planeRows.componentType().componentType().componentType())

        and:
        validated(nameRows.componentType())
        !validated(nameRows.componentType().componentType())

        and: 'nothing is copied to a type argument'
        validated(sizedNames.componentType())

        and:
        !validated(parameters[0].componentType())
        validated(parameters[1].componentType())
        validated(parameters[1].componentType().componentType())
    }

    void "test a constraint written on an array's component type stays on it beside the declaration's"() {
        given:
        def definition = buildBeanDefinition('test.Test','''
package test;

import java.util.List;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import io.micronaut.context.annotation.Executable;

@jakarta.inject.Singleton
class Test {

    @Executable
    public @NotEmpty java.util.@NotEmpty List<String>[] getOwnLists() {
        return null;
    }

    @Executable
    public @NotEmpty List<@NotBlank String>[] getCopiedLists() {
        return null;
    }

    @Executable
    public void setLists(@Size(min = 2) java.util.@Size(min = 2) List<@NotBlank String>[] lists) {
    }
}
''')
        def validated = { argument -> argument.annotationMetadata.hasAnnotation("io.micronaut.validation.annotation.ValidatedElement") }
        def own = definition.findMethod('getOwnLists').get().returnType.asArgument().componentType()
        def copied = definition.findMethod('getCopiedLists').get().returnType.asArgument().componentType()
        def parameter = definition.findMethod('setLists', List[]).get().arguments[0].componentType()

        expect: 'the @NotEmpty written on java.util.List, which javac copies nothing to, applies to each list'
        validated(own)
        own.annotationMetadata.hasAnnotation(NotEmpty)

        and: 'the copy of the declaration on List is removed, and the list validated for its type argument'
        validated(copied)
        !copied.annotationMetadata.hasAnnotation(NotEmpty)

        and: 'a parameter is read from the source too'
        validated(parameter)
        parameter.annotationMetadata.hasAnnotation(Size)
    }

    void "test recursive generic type parameter doesn't result in StackOverflow"() {
        given:
        BeanDefinition definition = buildBeanDefinition('test.TrackedSortedSet', '''\
package test;

import io.micronaut.inject.annotation.*;
import io.micronaut.context.annotation.*;

@jakarta.inject.Singleton
final class TrackedSortedSet<T extends java.lang.Comparable<? super T>> {
 public TrackedSortedSet(java.util.Collection<? extends T> initial) {
        super();
    }
}

''')
        expect:
        definition != null
    }

    void "test constraints on primitive value make method @Validated"() {
        given:
        def definition = buildBeanDefinition('test.Test','''
package test;

import jakarta.validation.constraints.NotBlank;
import io.micronaut.context.annotation.Executable;
import jakarta.validation.constraints.Min;

@jakarta.inject.Singleton
class Test {

    @Executable
    @Min(0)
    public int getInt() { return 0; }

    @Executable
    public void setInt(@Min(0) int num) {}
}
''')
        var getter = definition.findMethod("getInt")
        var setter = definition.findMethod("setInt", int.class)

        expect:
        getter.isPresent()
        getter.get().hasStereotype(VALIDATED_ANN)

        setter.isPresent()
        setter.get().hasStereotype(VALIDATED_ANN)
    }
}
