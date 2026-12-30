/*
 * Copyright 2017-2019 original authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.micronaut.validation

import groovy.json.JsonSlurper
import io.micronaut.aop.InterceptPhase
import io.micronaut.aop.InvocationContext
import io.micronaut.aop.MethodInterceptor
import io.micronaut.aop.MethodInvocationContext
import io.micronaut.context.ApplicationContext
import io.micronaut.context.annotation.ConfigurationProperties
import io.micronaut.context.exceptions.BeanInstantiationException
import org.jspecify.annotations.Nullable
import io.micronaut.core.convert.ConversionService
import io.micronaut.core.order.OrderUtil
import io.micronaut.core.type.Argument
import io.micronaut.http.HttpRequest
import io.micronaut.http.HttpResponse
import io.micronaut.http.HttpStatus
import io.micronaut.http.MediaType
import io.micronaut.http.annotation.Consumes
import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Get
import io.micronaut.http.annotation.Header
import io.micronaut.http.client.HttpClient
import io.micronaut.http.client.annotation.Client
import io.micronaut.http.client.exceptions.HttpClientResponseException
import io.micronaut.runtime.server.EmbeddedServer
import io.micronaut.validation.validator.DefaultValidatorConfiguration
import reactor.core.publisher.Flux
import spock.lang.Specification

import jakarta.validation.ConstraintViolationException
import jakarta.validation.constraints.*

/**
 * @author Graeme Rocher
 * @since 1.0
 */
class ValidatedSpec extends Specification {

    def "test order"() {
        given:
        def list = [new MethodInterceptor<Object, Object>() {

            @Override
            int getOrder() {
                return InterceptPhase.CACHE.getPosition()
            }

            @Nullable
            @Override
            Object intercept(MethodInvocationContext context) {
                return null
            }

            @Override
            @Nullable
            Object intercept(InvocationContext context) {
                return null
            }
        }, new ValidatingInterceptor(null, null, ConversionService.SHARED, new DefaultValidatorConfiguration())]
        OrderUtil.sort(list)

        expect:
        list[0] instanceof ValidatingInterceptor
        list[1] instanceof MethodInterceptor
    }

    def "test validated annotation validates beans"() {
        given:
        ApplicationContext beanContext = ApplicationContext.run()
        Foo foo = beanContext.getBean(Foo)

        when: "invalid data is passed"

        foo.testMe("aaa")

        then:
        def e = thrown(ConstraintViolationException)
        e.message == 'testMe.number: numeric value out of bounds (<3 digits>.<2 digits> expected)'

        when: "valid data is passed"
        def result = foo.testMe("100.00")

        then:
        result == "\$100.00"

        cleanup:
        beanContext.close()
    }

    def "test validated return value"() {
        given:
        ApplicationContext beanContext = ApplicationContext.run()
        Foo foo = beanContext.getBean(Foo)

        when:
        foo.notNull()

        then:
        def e = thrown(ConstraintViolationException)
        e.message == "notNull.<return value>: must not be null"

        cleanup:
        beanContext.close()
    }

    def "test validated return value without cascade"() {
        given:
        ApplicationContext beanContext = ApplicationContext.run()
        Foo foo = beanContext.getBean(Foo)

        when:
        foo.notNullBar()

        then:
        def e = thrown(ConstraintViolationException)
        e.message == "notNullBar.<return value>: must not be null"

        cleanup:
        beanContext.close()
    }

    def "test validate return value with cascading"() {
        given:
        ApplicationContext beanContext = ApplicationContext.run()
        Foo foo = beanContext.getBean(Foo)

        when:
        foo.cascadeValidateReturnValue()

        then:
        def e = thrown(ConstraintViolationException)
        e.message == "cascadeValidateReturnValue.<return value>.prop: must not be null"

        cleanup:
        beanContext.close()
    }

    def "test validate list return value with cascading"() {
        given:
        ApplicationContext beanContext = ApplicationContext.run()
        Foo foo = beanContext.getBean(Foo)

        when:
        foo.validateReturnList()

        then:
        def e = thrown(ConstraintViolationException)
        e.message == "validateReturnList.<return value>[0].prop: must not be null"

        cleanup:
        beanContext.close()
    }

    def "test validate the constraint of an inner array dimension of a return value"() {
        given:
        ApplicationContext beanContext = ApplicationContext.run()
        Foo foo = beanContext.getBean(Foo)

        when: 'the second row of String[] @NotEmpty [] is empty'
        foo.validateArrayRows()

        then:
        def e = thrown(ConstraintViolationException)
        e.message == "validateArrayRows.<return value>[1]<array element>: must not be empty"

        cleanup:
        beanContext.close()
    }

    def "test validate the constraint of an inner array dimension below one without annotations"() {
        given:
        ApplicationContext beanContext = ApplicationContext.run()
        Foo foo = beanContext.getBean(Foo)

        expect: 'every row of String[][] @NotEmpty [] has a name'
        foo.validatePlaneRows([["a"], ["b"]] as String[][])

        when: 'the second row of a plane that has rows is empty'
        foo.validatePlaneRows([["a"] as String[], new String[0]] as String[][])

        then:
        def e = thrown(ConstraintViolationException)
        e.message == "validatePlaneRows.<return value>[0][1]<array element>: must not be empty"

        cleanup:
        beanContext.close()
    }

    def "test the constraint of an array's component in a type argument applies to its elements when the array has the same constraint"() {
        given:
        ApplicationContext beanContext = ApplicationContext.run()
        Foo foo = beanContext.getBean(Foo)

        expect:
        foo.validateSizedNames("ab", "cd") == [["ab", "cd"] as String[]]
        foo.validateNonEmptyNames("a") == [["a"] as String[]]

        when: 'a name of List<@Size(min = 2) String @Size(min = 1) []> is too short'
        foo.validateSizedNames("x")

        then:
        def e = thrown(ConstraintViolationException)
        e.message == "validateSizedNames.<return value>[0][0]<array element>: size must be between 2 and 2147483647"

        when: 'the array is empty'
        foo.validateSizedNames()

        then:
        e = thrown(ConstraintViolationException)
        e.message == "validateSizedNames.<return value>[0]<list element>: size must be between 1 and 2147483647"

        when: 'a name of List<@NotEmpty String @NotEmpty []> is empty'
        foo.validateNonEmptyNames("a", "")

        then:
        e = thrown(ConstraintViolationException)
        e.message == "validateNonEmptyNames.<return value>[0][1]<array element>: must not be empty"

        when: 'the array is empty'
        foo.validateNonEmptyNames()

        then:
        e = thrown(ConstraintViolationException)
        e.message == "validateNonEmptyNames.<return value>[0]<list element>: must not be empty"

        cleanup:
        beanContext.close()
    }

    def "test a constraint written before an array return type applies to the array, not to its elements"() {
        given:
        ApplicationContext beanContext = ApplicationContext.run()
        Foo foo = beanContext.getBean(Foo)

        expect: 'an array holding an empty string is not empty'
        foo.validateNonEmptyArray("") == [""] as String[]

        when:
        foo.validateNonEmptyArray()

        then:
        def e = thrown(ConstraintViolationException)
        e.message == "validateNonEmptyArray.<return value>: must not be empty"

        cleanup:
        beanContext.close()
    }

    def "test the same constraint on an array and its inner dimension applies to both"() {
        given:
        ApplicationContext beanContext = ApplicationContext.run()
        Foo foo = beanContext.getBean(Foo)

        when:
        foo.validateNonEmptyRows(["a"] as String[], new String[0])

        then:
        def e = thrown(ConstraintViolationException)
        e.message == "validateNonEmptyRows.<return value>[1]<array element>: must not be empty"

        when:
        foo.validateNonEmptyRows()

        then:
        e = thrown(ConstraintViolationException)
        e.message == "validateNonEmptyRows.<return value>: must not be empty"

        cleanup:
        beanContext.close()
    }

    def "test the constraint of a type argument of an array's component applies through every dimension"() {
        given:
        ApplicationContext beanContext = ApplicationContext.run()
        Foo foo = beanContext.getBean(Foo)

        expect:
        foo.validateNameLists("c")[1][1] == ["c"]

        when: 'a name in a list of List<@NotBlank String>[][] is blank'
        foo.validateNameLists("c", " ")

        then:
        def e = thrown(ConstraintViolationException)
        e.message == "validateNameLists.<return value>[1][1][1]<list element>: must not be blank"

        cleanup:
        beanContext.close()
    }

    def "test a constraint written before an array of lists applies to the array, not to each list"() {
        given:
        ApplicationContext beanContext = ApplicationContext.run()
        Foo foo = beanContext.getBean(Foo)

        expect: 'each list of @Size(min = 2) List<@NotBlank String>[] holds one name'
        foo.validateSizedNameLists("a", "b").collect { it } == [["a"], ["b"]]

        when: 'a name is blank'
        foo.validateSizedNameLists("a", " ")

        then:
        def e = thrown(ConstraintViolationException)
        e.message == "validateSizedNameLists.<return value>[1][0]<list element>: must not be blank"

        when: 'the array holds one list'
        foo.validateSizedNameLists("a")

        then:
        e = thrown(ConstraintViolationException)
        e.message == "validateSizedNameLists.<return value>: size must be between 2 and 2147483647"

        cleanup:
        beanContext.close()
    }

    def "test an implementation inherits a constraint written on the list type of an array that the declaration has too"() {
        given:
        ApplicationContext beanContext = ApplicationContext.run()
        ArrayContract bean = beanContext.getBean(ArrayContract)

        when: 'an empty list first in a nonempty array, for @NotEmpty java.util.@NotEmpty List<String>[]'
        bean.nonEmptyLists("a")

        then: 'the empty list breaks its own @NotEmpty'
        def e = thrown(ConstraintViolationException)
        e.constraintViolations*.message == ['must not be empty']
        e.message.contains('nonEmptyLists.<return value>[0]')

        when: 'the parameter holds an empty list'
        bean.acceptNonEmptyLists([List.of(), List.of("a")] as List[])

        then:
        e = thrown(ConstraintViolationException)
        e.constraintViolations*.message == ['must not be empty']
        e.message.contains('acceptNonEmptyLists.lists[0]')

        when: 'the array is empty'
        bean.acceptNonEmptyLists(new List[0])

        then:
        e = thrown(ConstraintViolationException)
        e.message == "acceptNonEmptyLists.lists: must not be empty"

        cleanup:
        beanContext.close()
    }

    def "test an override that constrains the array keeps the constraint it inherits on the list type"() {
        given:
        ApplicationContext beanContext = ApplicationContext.run()
        ArrayContract bean = beanContext.getBean(ArrayContract)

        when: 'an empty list first in a nonempty array: the override @NotEmpty List<String>[] of java.util.@NotEmpty List<String>[]'
        bean.constrainedLists("a")

        then: 'the empty list breaks the inherited @NotEmpty'
        def e = thrown(ConstraintViolationException)
        e.constraintViolations*.message == ['must not be empty']
        e.message.contains('constrainedLists.<return value>[0]')

        when: 'the array is empty'
        bean.constrainedLists()

        then: 'it breaks the override\'s own @NotEmpty'
        e = thrown(ConstraintViolationException)
        e.message == "constrainedLists.<return value>: must not be empty"

        cleanup:
        beanContext.close()
    }

    def "test an override that constrains the array with a repeatable constraint keeps the one it inherits on the list type"() {
        given:
        ApplicationContext beanContext = ApplicationContext.run()
        ArrayContract bean = beanContext.getBean(ArrayContract)

        expect: 'three lists of one element: the override @Size(min = 3) List<String>[] of java.util.@Size(max = 4) List<String>[]'
        bean.boundedLists(1, 1, 1).length == 3

        when: 'a list holds five elements'
        bean.boundedLists(1, 5, 1)

        then: 'it breaks the inherited @Size(max = 4)'
        def e = thrown(ConstraintViolationException)
        e.constraintViolations*.message == ['size must be between 0 and 4']
        e.message.contains('boundedLists.<return value>[1]')

        when: 'the array holds two lists'
        bean.boundedLists(1, 1)

        then: 'it breaks the override\'s own @Size(min = 3)'
        e = thrown(ConstraintViolationException)
        e.message == "boundedLists.<return value>: size must be between 3 and 2147483647"

        cleanup:
        beanContext.close()
    }

    def "test an unannotated override cascades into the array its method's inherited @Valid applies to"() {
        given:
        ApplicationContext beanContext = ApplicationContext.run()
        ArrayContract bean = beanContext.getBean(ArrayContract)

        expect: 'a valid element of the override of @Valid ArrayPerson[] people(String)'
        bean.people("Alice")*.name() == ["Alice"]

        when: 'the element has a blank name'
        bean.people("")

        then:
        def e = thrown(ConstraintViolationException)
        e.constraintViolations*.message == ['must not be blank']
        e.message.contains('people.<return value>[0].name')

        when: 'a parameter of the override of acceptPeople(@Valid ArrayPerson[]) holds an element with a blank name'
        bean.acceptPeople([new ArrayPerson("")] as ArrayPerson[])

        then:
        e = thrown(ConstraintViolationException)
        e.constraintViolations*.message == ['must not be blank']
        e.message.contains('acceptPeople.people[0].name')

        when: 'its element is valid'
        bean.acceptPeople([new ArrayPerson("Alice")] as ArrayPerson[])

        then:
        noExceptionThrown()

        cleanup:
        beanContext.close()
    }

    def "test an override with two repeatable constraints on the array keeps the one it inherits on the list type, in either order (#method)"() {
        given:
        ApplicationContext beanContext = ApplicationContext.run()
        ArrayContract bean = beanContext.getBean(ArrayContract)

        expect: 'two lists within the inherited maximum: @Size(min = 1) and @Size(max = 2) on the array, java.util.@Size(max = 2) on the list type'
        bean."$method"(1, 2).length == 2

        when: 'a list holds three elements'
        bean."$method"(3)

        then: 'it breaks the inherited @Size(max = 2)'
        def e = thrown(ConstraintViolationException)
        e.constraintViolations*.message == ['size must be between 0 and 2']
        e.message.contains("${method}.<return value>[0]")

        when: 'the array holds three lists'
        bean."$method"(1, 1, 1)

        then: 'it breaks the override\'s @Size(max = 2)'
        e = thrown(ConstraintViolationException)
        e.message == "${method}.<return value>: size must be between 0 and 2"

        when: 'the array is empty'
        bean."$method"()

        then: 'it breaks the override\'s @Size(min = 1)'
        e = thrown(ConstraintViolationException)
        e.message == "${method}.<return value>: size must be between 1 and 2147483647"

        cleanup:
        beanContext.close()

        where:
        method << ['maxLists', 'reversedMaxLists']
    }

    def "test an override with two repeatable constraints on the array applies only the one it inherits to the list type, in either order (#method)"() {
        given:
        ApplicationContext beanContext = ApplicationContext.run()
        ArrayContract bean = beanContext.getBean(ArrayContract)

        expect: 'a list of three elements, above the array\'s maximum: @Size(min = 1) and @Size(max = 2) on the array, java.util.@Size(min = 1) on the list type'
        bean."$method"(3).length == 1

        when: 'a list is empty'
        bean."$method"(1, 0)

        then: 'it breaks the inherited @Size(min = 1)'
        def e = thrown(ConstraintViolationException)
        e.constraintViolations*.message == ['size must be between 1 and 2147483647']
        e.message.contains("${method}.<return value>[1]")

        when: 'the array holds three lists'
        bean."$method"(1, 1, 1)

        then: 'it breaks the override\'s @Size(max = 2)'
        e = thrown(ConstraintViolationException)
        e.message == "${method}.<return value>: size must be between 0 and 2"

        cleanup:
        beanContext.close()

        where:
        method << ['minLists', 'reversedMinLists']
    }

    def "test an implementation inherits the constraints of array components from the interface"() {
        given:
        ApplicationContext beanContext = ApplicationContext.run()
        ArrayContract bean = beanContext.getBean(ArrayContract)

        expect:
        bean.rows(["a"] as String[]).length == 1
        bean.nameLists("a", "b").length == 2
        bean.names("a").length == 1

        when: 'a row of String[] @NotEmpty [] is empty'
        bean.rows(["a"] as String[], new String[0])

        then:
        def e = thrown(ConstraintViolationException)
        e.message == "rows.<return value>[1]<array element>: must not be empty"

        when: 'a row of the parameter is empty'
        bean.acceptRows([new String[0]] as String[][])

        then:
        e = thrown(ConstraintViolationException)
        e.message == "acceptRows.rows[0]<array element>: must not be empty"

        when: 'a name of @Size(min = 2) List<@NotBlank String>[] is blank'
        bean.nameLists("a", " ")

        then:
        e = thrown(ConstraintViolationException)
        e.message == "nameLists.<return value>[1][0]<list element>: must not be blank"

        when: 'the array holds one list'
        bean.nameLists("a")

        then:
        e = thrown(ConstraintViolationException)
        e.message == "nameLists.<return value>: size must be between 2 and 2147483647"

        when: 'the array String @NotEmpty [] is empty'
        bean.names()

        then:
        e = thrown(ConstraintViolationException)
        e.message == "names.<return value>: must not be empty"

        when: 'the parameter String @NotEmpty [] is empty'
        bean.acceptNames(new String[0])

        then:
        e = thrown(ConstraintViolationException)
        e.message == "acceptNames.names: must not be empty"

        when: 'a row of String[][] overriding Object[] @NotEmpty [] is empty'
        bean.objectRows(["a"] as String[], new String[0])

        then:
        e = thrown(ConstraintViolationException)
        e.message == "objectRows.<return value>[1]<array element>: must not be empty"

        when: 'rows of two to four names for String[] @Size(max = 4) [] overriding String[] @Size(min = 2) []'
        def rows = bean.sizedRows(["a", "b"] as String[], ["a", "b", "c", "d"] as String[])

        then: 'both constraints are kept'
        rows.length == 2

        when: 'a row of one name'
        bean.sizedRows(["a"] as String[])

        then:
        e = thrown(ConstraintViolationException)
        e.message == "sizedRows.<return value>[0]<array element>: size must be between 2 and 2147483647"

        when: 'a row of five names'
        bean.sizedRows(["a", "b", "c", "d", "e"] as String[])

        then:
        e = thrown(ConstraintViolationException)
        e.message == "sizedRows.<return value>[0]<array element>: size must be between 0 and 4"

        when: 'String[][] overriding java.lang.@NotNull Object @NotEmpty [], of fewer dimensions, is empty'
        bean.objectArrays()

        then:
        e = thrown(ConstraintViolationException)
        e.message == "objectArrays.<return value>: must not be empty"

        when: 'it holds a null row'
        bean.objectArrays([null] as String[][])

        then:
        e = thrown(ConstraintViolationException)
        e.message == "objectArrays.<return value>[0]<array element>: must not be null"

        expect:
        bean.cloneableRows(["a"] as String[]).length == 1

        when: 'String[][] overriding Cloneable @NotEmpty [], whose String[] components are Cloneable, is empty'
        bean.cloneableRows()

        then:
        e = thrown(ConstraintViolationException)
        e.message == "cloneableRows.<return value>: must not be empty"

        cleanup:
        beanContext.close()
    }

    def "test a constraint written on the list type of an array keeps applying to each list beside the declaration's"() {
        given:
        ApplicationContext beanContext = ApplicationContext.run()
        Foo foo = beanContext.getBean(Foo)

        when: 'two lists of one name each, for @Size(min = 2) java.util.@Size(min = 3) List<@NotBlank String>[]'
        foo.validateExplicitlySizedNameLists("a", "b")

        then: 'each list is too small for its own @Size(min = 3)'
        def e = thrown(ConstraintViolationException)
        e.constraintViolations*.message.sort() == ['size must be between 3 and 2147483647'] * 2
        e.message.contains('validateExplicitlySizedNameLists.<return value>[0]')
        e.message.contains('validateExplicitlySizedNameLists.<return value>[1]')

        when: 'one list, which is too small for both'
        foo.validateExplicitlySizedNameLists("a")

        then:
        e = thrown(ConstraintViolationException)
        e.constraintViolations*.message.sort() == ['size must be between 2 and 2147483647', 'size must be between 3 and 2147483647']

        cleanup:
        beanContext.close()
    }

    def "test a constraint written on the list type of an array keeps applying to each list when the declaration has the same one"() {
        given:
        ApplicationContext beanContext = ApplicationContext.run()
        Foo foo = beanContext.getBean(Foo)

        when: 'two lists of one name each, for @Size(min = 2) java.util.@Size(min = 2) List<@NotBlank String>[]'
        foo.validateEquallySizedNameLists("a", "b")

        then: 'each list is too small for its own @Size(min = 2)'
        def e = thrown(ConstraintViolationException)
        e.constraintViolations*.message == ['size must be between 2 and 2147483647'] * 2
        e.message.contains('validateEquallySizedNameLists.<return value>[0]')
        e.message.contains('validateEquallySizedNameLists.<return value>[1]')

        when: 'one list of one name, too small for both'
        foo.validateEquallySizedNameLists("a")

        then:
        e = thrown(ConstraintViolationException)
        e.constraintViolations*.message == ['size must be between 2 and 2147483647'] * 2
        e.message.contains('validateEquallySizedNameLists.<return value>[0]')

        cleanup:
        beanContext.close()
    }

    def "test a constraint with no values written on the list type of an array keeps applying to each list when the declaration has the same one"() {
        given:
        ApplicationContext beanContext = ApplicationContext.run()
        Foo foo = beanContext.getBean(Foo)

        when: 'an empty list first in a nonempty array, for @NotEmpty java.util.@NotEmpty List<String>[]'
        foo.validateNonEmptyNameLists("a")

        then: 'the empty list breaks its own @NotEmpty'
        def e = thrown(ConstraintViolationException)
        e.constraintViolations*.message == ['must not be empty']
        e.message.contains('validateNonEmptyNameLists.<return value>[0]')

        cleanup:
        beanContext.close()
    }

    def "test the constraint of a primitive array's component in a type argument applies to its elements"() {
        given:
        ApplicationContext beanContext = ApplicationContext.run()
        Foo foo = beanContext.getBean(Foo)

        expect:
        foo.validatePositiveInts(1, 2)[0] == [1, 2] as int[]

        when:
        foo.validatePositiveInts(1, -2)

        then:
        def e = thrown(ConstraintViolationException)
        e.message == "validatePositiveInts.<return value>[0][1]<array element>: must be greater than 0"

        cleanup:
        beanContext.close()
    }

    def "test validate map return value with cascading"() {
        given:
        ApplicationContext beanContext = ApplicationContext.run()
        Foo foo = beanContext.getBean(Foo)

        when:
        foo.validateMap()

        then:
        def e = thrown(ConstraintViolationException)
        e.message == "validateMap.<return value>[barObj].prop: must not be null"

        cleanup:
        beanContext.close()
    }

    def "test validated controller validates @Valid classes"() {
        given:
        ApplicationContext context = ApplicationContext.run([
                'spec.name': getClass().simpleName
        ])
        EmbeddedServer embeddedServer = context.getBean(EmbeddedServer).start()
        HttpClient client = context.createBean(HttpClient, embeddedServer.getURL())
        EmbeddedServer server = ApplicationContext.run(EmbeddedServer)

        when:
        HttpResponse<String> response = client.toBlocking().exchange(
                HttpRequest.POST("/validated/pojo", '{"email":"abc","name":"Micronaut"}')
                        .contentType(MediaType.APPLICATION_JSON_TYPE),
                String
        )

        then:
        def e = thrown(HttpClientResponseException)
        e.response.code() == HttpStatus.BAD_REQUEST.code

        when:
        def result = new JsonSlurper().parseText((String) e.response.getBody().get())

        then:
        result._embedded.errors[0].message == 'pojo.email: Email should be valid'

        cleanup:
        server.close()
    }

    def "test validated controller validates @Valid classes with validation annotation set on class"() {
        given:
        ApplicationContext context = ApplicationContext.run([
                'spec.name': getClass().simpleName
        ])
        EmbeddedServer embeddedServer = context.getBean(EmbeddedServer).start()
        HttpClient client = context.createBean(HttpClient, embeddedServer.getURL())
        EmbeddedServer server = ApplicationContext.run(EmbeddedServer)

        when:
        HttpResponse<String> response = client.toBlocking().exchange(
                HttpRequest.POST("/validated/pojo", '{"email":"test@example.com","name":"test@example.com"}')
                        .contentType(MediaType.APPLICATION_JSON_TYPE),
                String
        )

        then:
        def e = thrown(HttpClientResponseException)
        e.response.code() == HttpStatus.BAD_REQUEST.code

        when:
        def result = new JsonSlurper().parseText((String) e.response.getBody().get())

        then:
        result._embedded.errors[0].message == 'pojo: Email and Name can not be identical'

        cleanup:
        server.close()
    }

    def "test validated controller validates @Valid classes with standard embedded errors"() {
        given:
        ApplicationContext context = ApplicationContext.run([
                'spec.name': getClass().simpleName
        ])
        EmbeddedServer embeddedServer = context.getBean(EmbeddedServer).start()
        HttpClient client = context.createBean(HttpClient, embeddedServer.getURL())
        EmbeddedServer server = ApplicationContext.run(EmbeddedServer)

        when:
        HttpResponse<String> response = client.toBlocking().exchange(
                HttpRequest.POST("/validated/pojo", '{"email":"abc","name":"Micronaut"}')
                        .contentType(MediaType.APPLICATION_JSON_TYPE),
                String
        )

        then:
        def e = thrown(HttpClientResponseException)
        e.response.code() == HttpStatus.BAD_REQUEST.code

        when:
        def result = new JsonSlurper().parseText((String) e.response.getBody().get())

        then:
        result.message == 'Bad Request'
        result._embedded.errors.size() == 1
        result._embedded.errors.find { it.message == 'pojo.email: Email should be valid' }

        cleanup:
        server.close()
    }

    def "test validated controller validates @Valid collection with standard embedded errors"() {
        given:
        ApplicationContext context = ApplicationContext.run([
                'spec.name': getClass().simpleName
        ])
        EmbeddedServer embeddedServer = context.getBean(EmbeddedServer).start()
        HttpClient client = context.createBean(HttpClient, embeddedServer.getURL())
        EmbeddedServer server = ApplicationContext.run(EmbeddedServer)

        when:
        HttpResponse<String> response = client.toBlocking().exchange(
                HttpRequest.POST("/validated/pojos", '[{"email":"abc"},{"email":"a@b.c","name":"Micronaut"},{"email":"a@b.c"}]')
                        .contentType(MediaType.APPLICATION_JSON_TYPE),
                String
        )

        then:
        def e = thrown(HttpClientResponseException)
        e.response.code() == HttpStatus.BAD_REQUEST.code

        when:
        def result = new JsonSlurper().parseText((String) e.response.getBody().get())

        then:
        result.message == 'Bad Request'
        result._embedded.errors.size() == 3
        result._embedded.errors.find { it.message == 'pojos[0].email: Email should be valid' }
        result._embedded.errors.find { it.message == 'pojos[0].name: must not be blank' }
        result._embedded.errors.find { it.message == 'pojos[2].name: must not be blank' }

        cleanup:
        server.close()
    }

    def "test validated controller with multiple violations"() {
        given:
        ApplicationContext context = ApplicationContext.run([
                'spec.name': getClass().simpleName
        ])
        EmbeddedServer embeddedServer = context.getBean(EmbeddedServer).start()
        HttpClient client = context.createBean(HttpClient, embeddedServer.getURL())
        EmbeddedServer server = ApplicationContext.run(EmbeddedServer)

        when:
        HttpResponse<String> response = client.toBlocking().exchange(
                HttpRequest.POST("/validated/pojo", '{"email":"abc"}')
                        .contentType(MediaType.APPLICATION_JSON_TYPE),
                String
        )

        then:
        def e = thrown(HttpClientResponseException)
        e.response.code() == HttpStatus.BAD_REQUEST.code

        when:
        def result = new JsonSlurper().parseText((String) e.response.getBody().get())

        then:
        result.message == 'Bad Request'
        result._embedded.errors.size() == 2
        result._embedded.errors.find { it.message == 'pojo.email: Email should be valid' }
        result._embedded.errors.find { it.message == 'pojo.name: must not be blank' }

        cleanup:
        server.close()
    }

    def "test validated controller args"() {
        given:
        ApplicationContext context = ApplicationContext.run([
                'spec.name': getClass().simpleName
        ])
        EmbeddedServer embeddedServer = context.getBean(EmbeddedServer).start()
        HttpClient client = context.createBean(HttpClient, embeddedServer.getURL())
        EmbeddedServer server = ApplicationContext.run(EmbeddedServer)

        when:
        Flux<HttpResponse<String>> flowable = Flux.from(client.exchange(
                HttpRequest.POST("/validated/args", '{"amount":"xxx"}')
                        .contentType(MediaType.APPLICATION_JSON_TYPE),
                String
        ))
        flowable.blockFirst()

        then:
        def e = thrown(HttpClientResponseException)
        e.response.code() == HttpStatus.BAD_REQUEST.code

        when:
        def result = new JsonSlurper().parseText((String) e.response.getBody().get())

        then:
        result._embedded.errors[0].message == 'amount: numeric value out of bounds (<3 digits>.<2 digits> expected)'

        cleanup:
        server.close()
    }

    def "test validated controller args with standard embedded errors"() {
        given:
        ApplicationContext context = ApplicationContext.run([
                'spec.name': getClass().simpleName
        ])
        EmbeddedServer embeddedServer = context.getBean(EmbeddedServer).start()
        HttpClient client = context.createBean(HttpClient, embeddedServer.getURL())
        EmbeddedServer server = ApplicationContext.run(EmbeddedServer)

        when:
        Flux<HttpResponse<String>> flowable = Flux.from(client.exchange(
                HttpRequest.POST("/validated/args", '{"amount":"xxx"}')
                        .contentType(MediaType.APPLICATION_JSON_TYPE),
                String
        ))
        flowable.blockFirst()

        then:
        def e = thrown(HttpClientResponseException)
        e.response.code() == HttpStatus.BAD_REQUEST.code

        when:
        def result = new JsonSlurper().parseText((String) e.response.getBody().get())

        then:
        result.message == 'Bad Request'
        result._embedded.errors.size() == 1
        result._embedded.errors.find { it.message == 'amount: numeric value out of bounds (<3 digits>.<2 digits> expected)' }

        cleanup:
        server.close()
    }

    void "test validated controller optional query param"() {
        given:
        ApplicationContext context = ApplicationContext.run([
                'spec.name': getClass().simpleName
        ])
        EmbeddedServer embeddedServer = context.getBean(EmbeddedServer).start()
        HttpClient client = context.createBean(HttpClient, embeddedServer.getURL())
        EmbeddedServer server = ApplicationContext.run(EmbeddedServer)

        when:
        Flux<HttpResponse<String>> flowable = Flux.from(client.exchange(
                HttpRequest.GET("/validated/optional?limit=0"),
                Argument.STRING,
                Argument.of(Map, String, Object)
        ))
        flowable.blockFirst()

        then:
        def e = thrown(HttpClientResponseException)
        e.response.code() == HttpStatus.BAD_REQUEST.code

        when:
        Map result = e.response.getBody(Argument.of(Map, String, Object)).get()

        then:
        result._embedded.errors[0].message == 'limit: must be greater than or equal to 1'

        cleanup:
        server.close()
    }

    void "test validated controller optional query param with standard embedded errors"() {
        given:
        ApplicationContext context = ApplicationContext.run([
                'spec.name': getClass().simpleName
        ])
        EmbeddedServer embeddedServer = context.getBean(EmbeddedServer).start()
        HttpClient client = context.createBean(HttpClient, embeddedServer.getURL())
        EmbeddedServer server = ApplicationContext.run(EmbeddedServer)

        when:
        Flux<HttpResponse<String>> flowable = Flux.from(client.exchange(
                HttpRequest.GET("/validated/optional?limit=0"),
                Argument.STRING,
                Argument.of(Map, String, Object)
        ))
        flowable.blockFirst()

        then:
        def e = thrown(HttpClientResponseException)
        e.response.code() == HttpStatus.BAD_REQUEST.code

        when:
        Map result = e.response.getBody(Argument.of(Map, String, Object)).get()

        then:
        result.message == 'Bad Request'
        result._embedded.errors.size() == 1
        result._embedded.errors.find { it.message == 'limit: must be greater than or equal to 1' }

        cleanup:
        server.close()
    }

    void "test validated controller empty optional query param"() {
        given:
        EmbeddedServer server = ApplicationContext.run(EmbeddedServer, [
                'spec.name': getClass().simpleName
        ])
        HttpClient client = server.applicationContext.createBean(HttpClient, server.getURL())

        when:
        Flux<HttpResponse<String>> flowable = Flux.from(client.exchange(
                HttpRequest.GET("/validated/optional"),
                Argument.STRING,
                Argument.of(Map, String, Object)
        ))
        def resp = flowable.blockFirst()

        then:
        noExceptionThrown()
        resp.body() == "true"

        cleanup:
        client.close()
        server.close()
    }

    void "test validated controller empty optional query param with not null"() {
        given:
        EmbeddedServer server = ApplicationContext.run(EmbeddedServer, [
                'spec.name': getClass().simpleName
        ])
        HttpClient client = server.applicationContext.createBean(HttpClient, server.getURL())

        when:
        Flux<HttpResponse<String>> flowable = Flux.from(client.exchange(
                HttpRequest.GET("/validated/optional/notNull"),
                Argument.STRING,
                Argument.of(Map, String, Object)
        ))
        flowable.blockFirst()

        then:
        def e = thrown(HttpClientResponseException)
        e.response.code() == HttpStatus.BAD_REQUEST.code

        when:
        Map result = e.response.getBody(Argument.of(Map, String, Object)).get()

        then:
        result._embedded.errors[0].message == 'limit: must not be null'

        cleanup:
        server.close()
    }

    void "test validated controller empty optional query param with not null with standard embedded errors"() {
        given:
        EmbeddedServer server = ApplicationContext.run(EmbeddedServer, [
                'spec.name': getClass().simpleName
        ])
        HttpClient client = server.applicationContext.createBean(HttpClient, server.getURL())

        when:
        Flux<HttpResponse<String>> flowable = Flux.from(client.exchange(
                HttpRequest.GET("/validated/optional/notNull"),
                Argument.STRING,
                Argument.of(Map, String, Object)
        ))
        flowable.blockFirst()

        then:
        def e = thrown(HttpClientResponseException)
        e.response.code() == HttpStatus.BAD_REQUEST.code

        when:
        Map result = e.response.getBody(Argument.of(Map, String, Object)).get()

        then:
        result.message == 'Bad Request'
        result._embedded.errors.size() == 1
        result._embedded.errors.find { it.message == 'limit: must not be null' }

        cleanup:
        server.close()
    }

    void "test validated response with annotation"() {
        given:
        EmbeddedServer server = ApplicationContext.run(EmbeddedServer)
        TestClient client = server.applicationContext.getBean(TestClient)

        when:
        client.test1("x")

        then:
        def e = thrown(HttpClientResponseException)
        e.response.getBody(Map).get()._embedded.errors[0].message == 'value: size must be between 2 and 2147483647'

        cleanup:
        server.close()
    }

    void "test validated response with annotation with standard embedded errors"() {
        given:
        EmbeddedServer server = ApplicationContext.run(EmbeddedServer)
        TestClient client = server.applicationContext.getBean(TestClient)

        when:
        client.test1("x")

        then:
        def e = thrown(HttpClientResponseException)

        when:
        def result = new JsonSlurper().parseText((String) e.response.getBody().get())

        then:
        result.message == 'Bad Request'
        result._embedded.errors.size() == 1
        result._embedded.errors.find { it.message == 'value: size must be between 2 and 2147483647' }

        cleanup:
        server.close()
    }

    void "test validated response raw exception creation and null"() {
        given:
        EmbeddedServer server = ApplicationContext.run(EmbeddedServer)
        TestClient client = server.applicationContext.getBean(TestClient)

        when:
        client.test3()

        then:
        def e = thrown(HttpClientResponseException)
        e.response.getBody(Map).get()._embedded.errors[0].message == 'something is invalid'

        cleanup:
        server.close()
    }

    void "test validated response raw exception creation and empty"() {
        given:
        EmbeddedServer server = ApplicationContext.run(EmbeddedServer)
        TestClient client = server.applicationContext.getBean(TestClient)

        when:
        client.test4()

        then:
        def e = thrown(HttpClientResponseException)
        e.response.getBody(Map).get()._embedded.errors[0].message == 'another thing is invalid'

        cleanup:
        server.close()
    }

    void "test a client can be validated"() {
        given:
        EmbeddedServer server = ApplicationContext.run(EmbeddedServer)
        TestClient client = server.applicationContext.getBean(TestClient)

        when:
        client.test5("")

        then:
        thrown(ConstraintViolationException)

        cleanup:
        server.close()
    }

    void "test a java client can be validated"() {
        given:
        EmbeddedServer server = ApplicationContext.run(EmbeddedServer)
        JavaClient client = server.applicationContext.getBean(JavaClient)

        when:
        client.test5("")

        then:
        thrown(ConstraintViolationException)
    }

    void "test validated controller with non introspected pojo"() {
        given:
        ApplicationContext context = ApplicationContext.run([
                'spec.name': getClass().simpleName
        ])
        EmbeddedServer embeddedServer = context.getBean(EmbeddedServer).start()
        HttpClient client = context.createBean(HttpClient, embeddedServer.getURL())
        EmbeddedServer server = ApplicationContext.run(EmbeddedServer)

        when:
        HttpResponse<String> response = client.toBlocking().exchange(
                HttpRequest.POST("/validated/no-introspection", '{"email":"a@a.com","name":"Micronaut"}')
                        .contentType(MediaType.APPLICATION_JSON_TYPE),
                String
        )

        then:
        def e = thrown(HttpClientResponseException)
        e.response.code() == HttpStatus.BAD_REQUEST.code

        when:
        def result = new JsonSlurper().parseText((String) e.response.getBody().get())

        then:
        result._embedded.errors[0].message == 'pojo: Cannot validate io.micronaut.validation.PojoNoIntrospection. No bean introspection present. Please add @Introspected to the class and ensure Micronaut annotation processing is enabled'

        cleanup:
        server.close()
    }

    void "test validated controller with non introspected pojo with standard embedded errors"() {
        given:
        ApplicationContext context = ApplicationContext.run([
                'spec.name': getClass().simpleName
        ])
        EmbeddedServer embeddedServer = context.getBean(EmbeddedServer).start()
        HttpClient client = context.createBean(HttpClient, embeddedServer.getURL())
        EmbeddedServer server = ApplicationContext.run(EmbeddedServer)

        when:
        HttpResponse<String> response = client.toBlocking().exchange(
                HttpRequest.POST("/validated/no-introspection", '{"email":"a@a.com","name":"Micronaut"}')
                        .contentType(MediaType.APPLICATION_JSON_TYPE),
                String
        )

        then:
        def e = thrown(HttpClientResponseException)
        e.response.code() == HttpStatus.BAD_REQUEST.code

        when:
        def result = new JsonSlurper().parseText((String) e.response.getBody().get())

        then:
        result.message == 'Bad Request'
        result._embedded.errors.size() == 1
        result._embedded.errors.find { it.message == 'pojo: Cannot validate io.micronaut.validation.PojoNoIntrospection. No bean introspection present. Please add @Introspected to the class and ensure Micronaut annotation processing is enabled' }

        cleanup:
        server.close()
    }

    void "test validated config props with annotations in abstract class"() {
        ApplicationContext context = ApplicationContext.run([
                'spec.name': getClass().simpleName
        ])

        when:
        context.getBean(Config)

        then:
        def ex = thrown(BeanInstantiationException)
        ex.message.contains("count - must be greater than or equal to 1")
    }

    @Client("/validated/tests")
    @Consumes(MediaType.TEXT_PLAIN)
    static interface TestClient {

        @Get(value = "/test1/{value}", produces = MediaType.TEXT_PLAIN)
        String test1(String value)

        @Get(value = "/test2/{value}", produces = MediaType.TEXT_PLAIN)
        String test2(String value)

        @Get(value = "/test3", produces = MediaType.TEXT_PLAIN)
        String test3()

        @Get(value = "/test4", produces = MediaType.TEXT_PLAIN)
        String test4()

        @Get(value = "/validated")
        String test5(@NotBlank @Header String header)
    }

    @Controller("/validated/tests")
    @Validated
    static class TestController {

        @Get(value = "/test1/{value}", produces = MediaType.TEXT_PLAIN)
        String test1(@Size(min = 2) String value) {
            return "got some " + value
        }

        @Get(value = "/test3", produces = MediaType.TEXT_PLAIN)
        String test3() {
            throw new ConstraintViolationException("something is invalid", null)
        }

        @Get(value = "/test4", produces = MediaType.TEXT_PLAIN)
        String test4() {
            throw new ConstraintViolationException("another thing is invalid", Collections.emptySet())
        }

        static class Some {

            private String thing

            @NotNull
            String getThing() {
                return thing
            }

            void setThing(String thing) {
                this.thing = thing
            }
        }
    }

    @ConfigurationProperties("my.config")
    static class Config {

        @NotNull
        @Min(1L)
        @Max(10L)
        Integer count = 0

    }

    abstract static class AbstractConfig {
        @NotNull
        @Min(1L)
        @Max(10L)
        Integer count = 0
    }

    def "test a declaration constraint javac copied to an array's component does not apply to its elements when the component has a type use constraint of its own"() {
        given:
        ApplicationContext beanContext = ApplicationContext.run()
        Foo foo = beanContext.getBean(Foo)

        expect: 'the names of @Size(min = 2) @NonBlankElement String[] may be shorter than 2'
        foo.validateNonBlankNames("a", "b") == ["a", "b"] as String[]

        when: 'a name is blank'
        foo.validateNonBlankNames("a", "")

        then: 'only the element constraint fails'
        def e = thrown(ConstraintViolationException)
        e.constraintViolations.size() == 1
        e.message == "validateNonBlankNames.<return value>[1]<array element>: must not be blank"

        when: 'the array is too short'
        foo.validateNonBlankNames("a")

        then:
        e = thrown(ConstraintViolationException)
        e.constraintViolations.size() == 1
        e.message == "validateNonBlankNames.<return value>: size must be between 2 and 2147483647"

        cleanup:
        beanContext.close()
    }

    def "test a declaration constraint javac copied to an array's component does not apply to the elements of its rows"() {
        given:
        ApplicationContext beanContext = ApplicationContext.run()
        Foo foo = beanContext.getBean(Foo)

        expect: 'the rows of @Size(min = 2) String[] @NotNull [] may hold short strings'
        foo.validateSizedRows(["x"] as String[], ["x"] as String[]).length == 2

        when: 'a row is null'
        foo.validateSizedRows(["x"] as String[], null)

        then:
        def e = thrown(ConstraintViolationException)
        e.constraintViolations.size() == 1
        e.message == "validateSizedRows.<return value>[1]<array element>: must not be null"

        when: 'there are too few rows'
        foo.validateSizedRows(["x"] as String[])

        then:
        e = thrown(ConstraintViolationException)
        e.constraintViolations.size() == 1
        e.message == "validateSizedRows.<return value>: size must be between 2 and 2147483647"

        cleanup:
        beanContext.close()
    }
}
