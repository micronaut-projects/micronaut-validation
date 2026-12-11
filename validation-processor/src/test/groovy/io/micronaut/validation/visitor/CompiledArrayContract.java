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
package io.micronaut.validation.visitor;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * Constraints on array components, read from the class file by the compilations of the tests, which do not visit it:
 * the {@code @Size} javac copied to the innermost components of {@link #nameLists(String...)} and
 * {@link #sizedNames(String...)} is still there, beside the {@code @Size(min = 3)} written on the list type of
 * {@link #explicitlySizedNameLists(String...)}.
 */
public interface CompiledArrayContract {

    String[] @NotEmpty [] rows(String[]... rows);

    @Size(min = 2) List<@NotBlank String>[] nameLists(String... names);

    @Size(min = 2) String[] sizedNames(String... names);

    @Size(min = 2) java.util.@Size(min = 3) List<@NotBlank String>[] explicitlySizedNameLists(String... names);
}
