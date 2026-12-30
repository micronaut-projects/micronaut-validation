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

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * Constraints on arrays and their components that an unannotated implementation inherits. {@link ArrayParitySpec}
 * compiles an implementation against this class file and against this source, in one compilation with it, and expects
 * the same constraints of both.
 */
public interface ParityContract {

    // on the declaration only: the array's

    @Size(min = 1) List<String>[] declared(int... sizes);

    void acceptDeclared(@Size(min = 1) List<String>[] lists);

    // on the component type only: each list's

    java.util.@Size(min = 1) List<String>[] component(int... sizes);

    void acceptComponent(java.util.@Size(min = 1) List<String>[] lists);

    // on both, with the same values

    @NotEmpty java.util.@NotEmpty List<String>[] identical(int... sizes);

    void acceptIdentical(@NotEmpty java.util.@NotEmpty List<String>[] lists);

    // on both, with other values

    @Size(min = 2) java.util.@Size(min = 3) List<String>[] different(int... sizes);

    void acceptDifferent(@Size(min = 2) java.util.@Size(min = 3) List<String>[] lists);

    // on both, with the same values written in another order

    @Size(min = 1, max = 2) java.util.@Size(max = 2, min = 1) List<String>[] reordered(int... sizes);

    void acceptReordered(@Size(min = 1, max = 2) java.util.@Size(max = 2, min = 1) List<String>[] lists);

    // on both, with the same values, a default written out on one

    @Size(min = 0, max = 2) java.util.@Size(max = 2) List<String>[] defaulted(int... sizes);

    void acceptDefaulted(@Size(min = 0, max = 2) java.util.@Size(max = 2) List<String>[] lists);

    // a repeatable constraint on the declaration, in either order, one of them on the component type too

    @Size(min = 1) @Size(max = 2) java.util.@Size(max = 2) List<String>[] repeated(int... sizes);

    void acceptRepeated(@Size(min = 1) @Size(max = 2) java.util.@Size(max = 2) List<String>[] lists);

    @Size(max = 2) @Size(min = 1) java.util.@Size(max = 2) List<String>[] reversed(int... sizes);

    void acceptReversed(@Size(max = 2) @Size(min = 1) java.util.@Size(max = 2) List<String>[] lists);

    // cascading into the elements

    @Valid ParityPerson[] people(String... names);

    void acceptPeople(@Valid ParityPerson[] people);

    // of more dimensions: the declaration's on the array, the dimension's on each row

    @NotEmpty String[] @NotEmpty [] rows(String[]... rows);

    void acceptRows(@NotEmpty String[] @NotEmpty [] rows);

    // overridden with a covariant array, String[][]

    Object[] @NotEmpty [] objectRows(String[]... rows);

    java.lang.@NotNull Object @NotEmpty [] objectArrays(String[]... rows);
}
