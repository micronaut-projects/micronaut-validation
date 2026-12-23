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

// tag::imports[]
import io.micronaut.core.annotation.AnnotationValue
import io.micronaut.validation.validator.constraints.{ConstraintValidator, ConstraintValidatorContext}
import jakarta.inject.Singleton

import java.time.Duration
import scala.util.Try
// end::imports[]

// tag::class[]
@Singleton
class MyValidatorBean extends ConstraintValidator[DurationPattern, Object]:

  override def isValid(
      value: Object,
      annotationMetadata: AnnotationValue[DurationPattern],
      context: ConstraintValidatorContext): Boolean =
    context.messageTemplate("invalid duration ({validatedValue}), additional custom message") // <1>
    Option(value).forall(v => Try(Duration.parse(v.toString)).isSuccess)
// end::class[]
