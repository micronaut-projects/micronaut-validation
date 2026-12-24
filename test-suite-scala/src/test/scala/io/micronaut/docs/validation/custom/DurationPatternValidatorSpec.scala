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
package io.micronaut.docs.validation.custom

import io.micronaut.test.extensions.junit5.annotation.MicronautTest
import io.micronaut.validation.validator.constraints.ConstraintValidator
import jakarta.inject.Inject
import jakarta.validation.ConstraintViolationException
import org.junit.jupiter.api.Assertions.{assertEquals, assertThrows, assertTrue}
import org.junit.jupiter.api.Test

import java.util.ServiceLoader
import scala.compiletime.uninitialized
import scala.jdk.CollectionConverters.*

@MicronautTest
class DurationPatternValidatorSpec:

  @Test
  def testServiceLoader(): Unit =
    val services = ServiceLoader.load(classOf[ConstraintValidator[?, ?]]).asScala
    assertTrue(services.exists(_.isInstanceOf[DurationPatternValidator]))

  @Test
  def testOnlyParseableDurationsAreValid(): Unit =
    assertEquals("Person Fred is off on holiday for 90 minutes", holidayService.startHoliday("Fred", "PT1H30M"))

    // Hours need the T prefix
    assertThrows(classOf[ConstraintViolationException], () => holidayService.startHoliday("Fred", "P1H"))

  // tag::test[]
  @Inject
  var holidayService: HolidayService = uninitialized

  @Test
  def testCustomValidator(): Unit =
    val exception = assertThrows(classOf[ConstraintViolationException], () =>
      holidayService.startHoliday("Fred", "junk") // <1>
    )

    assertEquals("startHoliday.duration: invalid duration (junk), additional custom message", exception.getMessage) // <2>

  // Issue:: micronaut-core/issues/6519
  @Test
  def testCustomAndDefaultValidator(): Unit =
    val exception = assertThrows(classOf[ConstraintViolationException], () =>
      holidayService.startHoliday("fromDurationJunk", "toDurationJunk", "")
    )

    val messages = exception.getConstraintViolations.asScala
      .map(violation => violation.getPropertyPath.toString -> violation.getMessage)
      .toMap
    assertEquals("must not be blank", messages("startHoliday.person"))
    assertEquals("invalid duration (fromDurationJunk), additional custom message", messages("startHoliday.fromDuration"))
    assertEquals("invalid duration (toDurationJunk), additional custom message", messages("startHoliday.toDuration"))
  // end::test[]
