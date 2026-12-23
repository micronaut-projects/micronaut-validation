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

import io.micronaut.context.annotation.Executable
import jakarta.inject.Singleton
import jakarta.validation.constraints.NotBlank

import java.time.Duration

// tag::class[]
@Singleton
class HolidayService:

  @Executable
  def startHoliday(@NotBlank person: String, @DurationPattern duration: String): String =
    val d = Duration.parse(duration)
    s"Person $person is off on holiday for ${d.toMinutes} minutes"

  def startHoliday(
      @DurationPattern fromDuration: String,
      @DurationPattern toDuration: String,
      @NotBlank person: String): String =
    val d = Duration.parse(fromDuration)
    val e = Duration.parse(toDuration)
    s"Person $person is off on holiday from $d to $e"
// end::class[]
