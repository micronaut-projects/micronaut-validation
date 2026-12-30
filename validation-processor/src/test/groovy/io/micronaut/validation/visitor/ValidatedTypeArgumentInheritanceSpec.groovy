package io.micronaut.validation.visitor

import io.micronaut.annotation.processing.test.AbstractTypeElementSpec
import io.micronaut.validation.annotation.ValidatedElement
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotEmpty
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Size

class ValidatedTypeArgumentInheritanceSpec extends AbstractTypeElementSpec {

    final static String VALIDATED_ANN = "io.micronaut.validation.Validated"

    void "test constraints inherit for generic parameters"() {
        given:
        def definition = buildBeanDefinition('test.Test','''
package test;

import java.util.List;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@jakarta.inject.Singleton
class Test implements TestBase {
    @Override
    public void setList(List<List<String>> list) {
    }
}

interface TestBase {
    @io.micronaut.context.annotation.Executable
    void setList(List<@NotNull List<@Pattern(regexp = "[a-zA-Z]+") @Size(min = 3) @NotNull String>> list);
}
''')
        when:
        def method = definition.getRequiredMethod("setList", List<List<String>>)

        then:
        method.hasStereotype(VALIDATED_ANN)
        method.arguments.size() == 1
        method.arguments[0].annotationMetadata.hasAnnotation(ValidatedElement)
        method.arguments[0].typeParameters.size() == 1

        def firstTypeParamAnnMetadataAnnMetadata = method.arguments[0].typeParameters[0].annotationMetadata

        firstTypeParamAnnMetadataAnnMetadata.hasAnnotation(NotNull)
        firstTypeParamAnnMetadataAnnMetadata.hasAnnotation(ValidatedElement)
        method.arguments[0].typeParameters[0].typeParameters.size() == 1

        def secTypeParamAnnMetadata = method.arguments[0].typeParameters[0].typeParameters[0].annotationMetadata

        secTypeParamAnnMetadata.hasAnnotation(NotNull)
        secTypeParamAnnMetadata.hasAnnotation(Size)
        secTypeParamAnnMetadata.getAnnotation(Size).intValue("min").orElse(-1) == 3
        secTypeParamAnnMetadata.hasAnnotation(Pattern)
        secTypeParamAnnMetadata.getAnnotation(Pattern).stringValue("regexp").orElse(null) == "[a-zA-Z]+"
    }

    void "test constraints inherit for generic parameters of return type"() {
        given:
        def definition = buildBeanDefinition('test.Test','''
package test;

import java.util.List;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@jakarta.inject.Singleton
class Test implements TestBase {
    @Override
    public List<List<String>> getList() {
        return null;
    }
}

interface TestBase {
    @io.micronaut.context.annotation.Executable
    List<@NotNull List<@Pattern(regexp = "[a-zA-Z]+") @Size(min = 3) @NotNull String>> getList();
}
''')
        when:
        def method = definition.getRequiredMethod("getList")

        then:
        method.hasStereotype(VALIDATED_ANN)
        method.returnType.annotationMetadata.hasAnnotation("io.micronaut.validation.annotation.ValidatedElement")
        method.returnType.typeParameters.size() == 1
        def firstTypeParamAnnMetadataAnnMetadata = method.returnType.typeParameters[0].annotationMetadata

        firstTypeParamAnnMetadataAnnMetadata.hasAnnotation(NotNull)
        firstTypeParamAnnMetadataAnnMetadata.hasAnnotation(ValidatedElement)
        method.returnType.typeParameters[0].typeParameters.size() == 1

        def secTypeParamAnnMetadata = method.returnType.typeParameters[0].typeParameters[0].annotationMetadata

        secTypeParamAnnMetadata.hasAnnotation(NotNull)
        secTypeParamAnnMetadata.hasAnnotation(Size)
        secTypeParamAnnMetadata.getAnnotation(Size).intValue("min").orElse(-1) == 3
        secTypeParamAnnMetadata.hasAnnotation(Pattern)
        secTypeParamAnnMetadata.getAnnotation(Pattern).stringValue("regexp").orElse(null) == "[a-zA-Z]+"
    }

    void "test constraints inherit for deep generic parameters"() {
        given:
        def definition = buildBeanDefinition('test.Test','''
package test;

import java.util.List;
import java.util.Map;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@jakarta.inject.Singleton
class Test implements TestBase {
    @Override
    public void map(Map<@NotBlank String, List<@NotNull List<@NotBlank String>>> list) {
    }
}

interface TestBase {
    @io.micronaut.context.annotation.Executable
    void map(Map<String, List<@NotNull List<@Pattern(regexp = "[a-zA-Z]+") @Size(min = 3) @NotNull String>>> list);
}
''')
        when:
        def method = definition.getRequiredMethod("map", Map<String, List<String>>)

        then:
        method.hasStereotype(VALIDATED_ANN)
        method.arguments.size() == 1
        method.arguments[0].annotationMetadata.hasAnnotation("io.micronaut.validation.annotation.ValidatedElement")
        method.arguments[0].typeParameters.size() == 2
        method.arguments[0].typeParameters[0].annotationMetadata.hasAnnotation(NotBlank)
        method.arguments[0].typeParameters[0].annotationMetadata.hasAnnotation(ValidatedElement)
        method.arguments[0].typeParameters[1].annotationMetadata.hasAnnotation(ValidatedElement)
        method.arguments[0].typeParameters[1].typeParameters.length == 1
        method.arguments[0].typeParameters[1].typeParameters[0].annotationMetadata.hasAnnotation(ValidatedElement)
        method.arguments[0].typeParameters[1].typeParameters[0].annotationMetadata.hasAnnotation(NotNull)

        method.arguments[0].typeParameters[1].typeParameters[0].typeParameters.length == 1
        method.arguments[0].typeParameters[1].typeParameters[0].typeParameters[0].annotationMetadata.hasAnnotation(ValidatedElement)
        method.arguments[0].typeParameters[1].typeParameters[0].typeParameters[0].annotationMetadata.hasAnnotation(Pattern)
        method.arguments[0].typeParameters[1].typeParameters[0].typeParameters[0].annotationMetadata.hasAnnotation(NotNull)
        method.arguments[0].typeParameters[1].typeParameters[0].typeParameters[0].annotationMetadata.hasAnnotation(Size)
        method.arguments[0].typeParameters[1].typeParameters[0].typeParameters[0].annotationMetadata.hasAnnotation(NotBlank)
    }

    void "test constraints inherit for generic parameters from abstract class"() {
        given:
        def definition = buildBeanDefinition('test.Test','''
package test;

import java.util.*;
import jakarta.validation.constraints.Size;

@jakarta.inject.Singleton
class Test extends AbstractTest {
    @Override
    public void map(Map<String, @Size(min=2) String> value) {
    }
}

abstract class AbstractTest {
    void map(Map<String, @Size(min=2) String> value) {

    }
}
''')
        when:
        def method = definition.getRequiredMethod("map", Map<String, List<String>>)

        then:
        method.hasStereotype(VALIDATED_ANN)
        method.arguments.size() == 1
        method.arguments[0].annotationMetadata.hasAnnotation("io.micronaut.validation.annotation.ValidatedElement")
        method.arguments[0].typeParameters.size() == 2
        var anns = method.arguments[0].typeParameters[1].annotationMetadata.getAnnotationValuesByType(Size)
        anns.size() == 1
        anns.get(0).intValue("min").get() == 2
    }

    void "test a constraint written on the component type of an array with the declaration's values is inherited onto the component"() {
        given:
        def definition = buildBeanDefinition('test.Test', '''
package test;

import java.util.List;

import jakarta.validation.constraints.NotEmpty;

@jakarta.inject.Singleton
class Test implements TestBase {
    @Override
    public List<String>[] lists() {
        return null;
    }

    @Override
    public void acceptLists(List<String>[] lists) {
    }
}

interface TestBase {
    @io.micronaut.context.annotation.Executable
    @NotEmpty java.util.@NotEmpty List<String>[] lists();

    @io.micronaut.context.annotation.Executable
    void acceptLists(@NotEmpty java.util.@NotEmpty List<String>[] lists);
}
''')
        when:
        def lists = definition.getRequiredMethod("lists").returnType.asArgument()
        def acceptLists = definition.getRequiredMethod("acceptLists", List[]).arguments[0]

        then: 'the second @NotEmpty applies to each list'
        lists.componentType().annotationMetadata.hasStereotype(NotEmpty)
        lists.componentType().annotationMetadata.hasAnnotation(ValidatedElement)
        acceptLists.componentType().annotationMetadata.hasStereotype(NotEmpty)
        acceptLists.componentType().annotationMetadata.hasAnnotation(ValidatedElement)

        and: 'the first to the array'
        definition.getRequiredMethod("lists").annotationMetadata.hasStereotype(NotEmpty)
        acceptLists.annotationMetadata.hasStereotype(NotEmpty)
    }

    void "test constraints of array components inherit onto the components, not onto the array"() {
        given:
        def definition = buildBeanDefinition('test.Test','''
package test;

import java.util.List;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

@jakarta.inject.Singleton
class Test implements TestBase {
    @Override
    public String[][] rows(String[]... rows) {
        return rows;
    }

    @Override
    public void acceptRows(String[][] rows) {
    }

    @Override
    public List<String>[] nameLists(String... names) {
        return null;
    }

    @Override
    public String[] @Size(min = 5) [] sizedRows(String[]... rows) {
        return rows;
    }

    @Override
    public String[] @Size(min = 2) [] sameSizedRows(String[]... rows) {
        return rows;
    }

    @Override
    public String[][] objectRows(String[]... rows) {
        return rows;
    }
}

interface TestBase {
    @io.micronaut.context.annotation.Executable
    String[] @NotEmpty [] rows(String[]... rows);

    @io.micronaut.context.annotation.Executable
    void acceptRows(String[] @NotEmpty [] rows);

    @io.micronaut.context.annotation.Executable
    @Size(min = 2) List<@NotBlank String>[] nameLists(String... names);

    @io.micronaut.context.annotation.Executable
    String[] @Size(min = 2) [] sizedRows(String[]... rows);

    @io.micronaut.context.annotation.Executable
    String[] @Size(min = 2) [] sameSizedRows(String[]... rows);

    @io.micronaut.context.annotation.Executable
    Object[] @NotEmpty [] objectRows(String[]... rows);
}
''')
        def rows = definition.getRequiredMethod("rows", String[][]).returnType.asArgument()
        def acceptRows = definition.getRequiredMethod("acceptRows", String[][]).arguments[0]
        def nameLists = definition.getRequiredMethod("nameLists", String[]).returnType.asArgument()
        def sizedRows = definition.getRequiredMethod("sizedRows", String[][]).returnType.asArgument()
        def sameSizedRows = definition.getRequiredMethod("sameSizedRows", String[][]).returnType.asArgument()
        def objectRows = definition.getRequiredMethod("objectRows", String[][]).returnType.asArgument()

        expect: 'the constraint of the inner dimension is on the component, not on the array'
        !rows.annotationMetadata.hasStereotype(NotEmpty)
        rows.componentType().annotationMetadata.hasStereotype(NotEmpty)
        rows.componentType().annotationMetadata.hasAnnotation(ValidatedElement)
        !rows.componentType().componentType().annotationMetadata.hasStereotype(NotEmpty)

        and:
        !acceptRows.annotationMetadata.hasStereotype(NotEmpty)
        acceptRows.componentType().annotationMetadata.hasStereotype(NotEmpty)
        acceptRows.componentType().annotationMetadata.hasAnnotation(ValidatedElement)

        and: 'the @Size javac copied to the innermost component of the declaration stays off the component'
        nameLists.componentType().annotationMetadata.hasAnnotation(ValidatedElement)
        !nameLists.componentType().annotationMetadata.hasStereotype(Size)
        nameLists.componentType().typeParameters[0].annotationMetadata.hasStereotype(NotBlank)

        and: 'a component that declares a repeatable constraint itself keeps its own beside the parent\'s, once each'
        sizedRows.componentType().annotationMetadata.getAnnotationValuesByType(Size)*.intValue("min")*.asInt.sort() == [2, 5]
        sameSizedRows.componentType().annotationMetadata.getAnnotationValuesByType(Size)*.intValue("min")*.asInt == [2]

        and: 'a covariant array inherits onto its components'
        !objectRows.annotationMetadata.hasStereotype(NotEmpty)
        objectRows.componentType().annotationMetadata.hasStereotype(NotEmpty)
        objectRows.componentType().annotationMetadata.hasAnnotation(ValidatedElement)
    }

    void "test constraints of array components inherit from a compiled interface, without the copies of its declaration annotations"() {
        given:
        def definition = buildBeanDefinition('test.Test','''
package test;

import java.util.List;

@jakarta.inject.Singleton
class Test implements io.micronaut.validation.visitor.CompiledArrayContract {
    @Override
    public String[][] rows(String[]... rows) {
        return rows;
    }

    @Override
    public List<String>[] nameLists(String... names) {
        return null;
    }

    @Override
    public String[] sizedNames(String... names) {
        return names;
    }

    @Override
    public List<String>[] explicitlySizedNameLists(String... names) {
        return null;
    }

    @Override
    public List<String>[] nonEmptyLists(String... names) {
        return null;
    }

    @Override
    public void acceptNonEmptyLists(List<String>[] lists) {
    }

    @Override
    public List<String>[] declaredNonEmptyLists(String... names) {
        return null;
    }

    @Override
    public void acceptDeclaredNonEmptyLists(List<String>[] lists) {
    }
}
''')
        def rows = definition.getRequiredMethod("rows", String[][]).returnType.asArgument()
        def nameLists = definition.getRequiredMethod("nameLists", String[]).returnType.asArgument()
        def sizedNames = definition.getRequiredMethod("sizedNames", String[]).returnType.asArgument()
        def explicitlySized = definition.getRequiredMethod("explicitlySizedNameLists", String[]).returnType.asArgument()
        def nonEmptyLists = definition.getRequiredMethod("nonEmptyLists", String[]).returnType.asArgument()
        def acceptNonEmptyLists = definition.getRequiredMethod("acceptNonEmptyLists", List[]).arguments[0]
        def declaredNonEmptyLists = definition.getRequiredMethod("declaredNonEmptyLists", String[]).returnType.asArgument()
        def acceptDeclaredNonEmptyLists = definition.getRequiredMethod("acceptDeclaredNonEmptyLists", List[]).arguments[0]

        expect:
        !rows.annotationMetadata.hasStereotype(NotEmpty)
        rows.componentType().annotationMetadata.hasStereotype(NotEmpty)
        rows.componentType().annotationMetadata.hasAnnotation(ValidatedElement)

        and: 'the @Size of the declaration is not inherited onto the component, it applies to the array'
        nameLists.annotationMetadata.hasStereotype(Size)
        nameLists.componentType().annotationMetadata.hasAnnotation(ValidatedElement)
        !nameLists.componentType().annotationMetadata.hasStereotype(Size)
        nameLists.componentType().typeParameters[0].annotationMetadata.hasStereotype(NotBlank)

        and: 'nor onto a component that is not validated'
        sizedNames.annotationMetadata.hasStereotype(Size)
        !sizedNames.componentType().annotationMetadata.hasStereotype(Size)
        !sizedNames.componentType().annotationMetadata.hasAnnotation(ValidatedElement)

        and: 'a @Size written on the list type itself, with other values than the declaration\'s, is inherited onto the component'
        explicitlySized.annotationMetadata.intValue(Size, "min").asInt == 2
        explicitlySized.componentType().annotationMetadata.hasAnnotation(ValidatedElement)
        explicitlySized.componentType().annotationMetadata.intValue(Size, "min").asInt == 3

        and: 'a @NotEmpty written on the list type itself, with the declaration\'s values, is inherited onto the component of the return type'
        nonEmptyLists.annotationMetadata.hasStereotype(NotEmpty)
        nonEmptyLists.componentType().annotationMetadata.hasStereotype(NotEmpty)
        nonEmptyLists.componentType().annotationMetadata.hasAnnotation(ValidatedElement)

        and: 'and of the parameter'
        acceptNonEmptyLists.annotationMetadata.hasStereotype(NotEmpty)
        acceptNonEmptyLists.componentType().annotationMetadata.hasStereotype(NotEmpty)
        acceptNonEmptyLists.componentType().annotationMetadata.hasAnnotation(ValidatedElement)

        and: 'the copy of a declaration\'s @NotEmpty alone applies to the array'
        declaredNonEmptyLists.annotationMetadata.hasStereotype(NotEmpty)
        !declaredNonEmptyLists.componentType().annotationMetadata.hasStereotype(NotEmpty)
        !declaredNonEmptyLists.componentType().annotationMetadata.hasAnnotation(ValidatedElement)
        acceptDeclaredNonEmptyLists.annotationMetadata.hasStereotype(NotEmpty)
        !acceptDeclaredNonEmptyLists.componentType().annotationMetadata.hasStereotype(NotEmpty)
        !acceptDeclaredNonEmptyLists.componentType().annotationMetadata.hasAnnotation(ValidatedElement)
    }

}
