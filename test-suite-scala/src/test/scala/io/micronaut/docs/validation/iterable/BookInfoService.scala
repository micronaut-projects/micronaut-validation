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
package io.micronaut.docs.validation.iterable

import jakarta.inject.Singleton
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank

// tag::validate-iterables[]
@Singleton
class BookInfoService:
  def setBookAuthors(
      @NotBlank bookName: String,
      authors: java.util.List[String @NotBlank] // <1>
  ): Unit =
    println(s"Set book authors for book $bookName")

  def setBookSectionPages(
      @NotBlank bookName: String,
      sectionStartPages: java.util.Map[String @NotBlank, Integer @Min(value = 1)] // <2>
  ): Unit =
    println(s"Set the start pages for all sections of book $bookName")
// end::validate-iterables[]
