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
package io.micronaut.validation;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * Constraints on array components that an implementation inherits.
 */
public interface ArrayContract {

    String[] @NotEmpty [] rows(String[]... rows);

    void acceptRows(String[] @NotEmpty [] rows);

    @Size(min = 2) List<@NotBlank String>[] nameLists(String... names);

    String @NotEmpty [] names(String... names);

    void acceptNames(String @NotEmpty [] names);

    Object[] @NotEmpty [] objectRows(String[]... rows);

    String[] @Size(min = 2) [] sizedRows(String[]... rows);

    java.lang.@NotNull Object @NotEmpty [] objectArrays(String[]... rows);

    Cloneable @NotEmpty [] cloneableRows(String[]... rows);

    @NotEmpty java.util.@NotEmpty List<String>[] nonEmptyLists(String... names);

    void acceptNonEmptyLists(@NotEmpty java.util.@NotEmpty List<String>[] lists);

    java.util.@NotEmpty List<String>[] constrainedLists(String... names);

    java.util.@Size(max = 4) List<String>[] boundedLists(int... sizes);

    @Valid ArrayPerson[] people(String name);

    void acceptPeople(@Valid ArrayPerson[] people);

    java.util.@Size(max = 2) List<String>[] maxLists(int... sizes);

    java.util.@Size(max = 2) List<String>[] reversedMaxLists(int... sizes);

    java.util.@Size(min = 1) List<String>[] minLists(int... sizes);

    java.util.@Size(min = 1) List<String>[] reversedMinLists(int... sizes);
}
