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
package io.micronaut.docs.validation.pojo

// tag::imports[]
import io.micronaut.docs.validation.Person
import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import io.micronaut.validation.validator.Validator
import jakarta.inject.Inject
import jakarta.validation.ConstraintViolationException
import org.junit.jupiter.api.Assertions.{assertEquals, assertThrows}
import org.junit.jupiter.api.Test

import scala.compiletime.uninitialized
// end::imports[]

@MicronautTest
class PersonServiceSpec:

  // tag::validator[]
  @Inject
  var validator: Validator = uninitialized

  @Test
  def testThatPersonIsValidWithValidator(): Unit =
    val person = Person(name = "", age = 10)

    val constraintViolations = validator.validate(person) // <1>

    assertEquals(2, constraintViolations.size) // <2>
  // end::validator[]

  // tag::validate-service[]
  @Inject
  var personService: PersonService = uninitialized

  @Test
  def testThatPersonIsValid(): Unit =
    val person = Person(name = "", age = 10)

    val exception = assertThrows(classOf[ConstraintViolationException], () =>
      personService.sayHello(person) // <1>
    )

    assertEquals(2, exception.getConstraintViolations.size) // <2>
  // end::validate-service[]
