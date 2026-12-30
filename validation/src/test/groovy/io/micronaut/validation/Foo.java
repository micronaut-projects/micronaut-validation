/*
 * Copyright 2017-2020 original authors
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

import io.micronaut.core.annotation.Introspected;
import jakarta.inject.Singleton;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * @author Graeme Rocher
 * @since 1.0
 */
@Validated
@Singleton
public class Foo {

    public String testMe(@Digits(integer = 3, fraction = 2) String number) {
        return '$' + number;
    }

    @NotNull
    public String notNull() {
        return null;
    }

    @NotNull
    public Bar notNullBar() {
        return null;
    }

    @Valid
    public Bar cascadeValidateReturnValue() {
        return new Bar();
    }

    public List<@Valid Bar> validateReturnList() {
        return Collections.singletonList(new Bar());
    }

    public Map<String, @Valid Bar> validateMap() {
        return Collections.singletonMap("barObj", new Bar());
    }

    public String[] @NotEmpty [] validateArrayRows() {
        return new String[][] {new String[] {"row"}, new String[0]};
    }

    public @NotEmpty String[] validateNonEmptyArray(String... names) {
        return names;
    }

    public @NotEmpty String[] @NotEmpty [] validateNonEmptyRows(String[]... rows) {
        return rows;
    }

    public List<@Positive int[]> validatePositiveInts(int... values) {
        return Collections.singletonList(values);
    }

    public String[][] @NotEmpty [] validatePlaneRows(String[][]... planes) {
        return planes;
    }

    public List<@Size(min = 2) String @Size(min = 1) []> validateSizedNames(String... names) {
        return Collections.singletonList(names);
    }

    public List<@NotEmpty String @NotEmpty []> validateNonEmptyNames(String... names) {
        return Collections.singletonList(names);
    }

    @SuppressWarnings("unchecked")
    public @Size(min = 2) List<@NotBlank String>[] validateSizedNameLists(String... names) {
        List<String>[] lists = new List[names.length];
        for (int i = 0; i < names.length; i++) {
            lists[i] = List.of(names[i]);
        }
        return lists;
    }

    @SuppressWarnings("unchecked")
    public @Size(min = 2) java.util.@Size(min = 3) List<@NotBlank String>[] validateExplicitlySizedNameLists(String... names) {
        List<String>[] lists = new List[names.length];
        for (int i = 0; i < names.length; i++) {
            lists[i] = List.of(names[i]);
        }
        return lists;
    }

    @SuppressWarnings("unchecked")
    public @Size(min = 2) java.util.@Size(min = 2) List<@NotBlank String>[] validateEquallySizedNameLists(String... names) {
        List<String>[] lists = new List[names.length];
        for (int i = 0; i < names.length; i++) {
            lists[i] = List.of(names[i]);
        }
        return lists;
    }

    @SuppressWarnings("unchecked")
    public @NotEmpty java.util.@NotEmpty List<String>[] validateNonEmptyNameLists(String... names) {
        List<String>[] lists = new List[] {List.of(), List.of(names)};
        return lists;
    }

    @SuppressWarnings("unchecked")
    public List<@NotBlank String>[][] validateNameLists(String... names) {
        return new List[][] {new List[] {List.of("a")}, new List[] {List.of("b"), List.of(names)}};
    }

    public @Size(min = 2) @NonBlankElement String[] validateNonBlankNames(String... names) {
        return names;
    }

    public @Size(min = 2) String[] @NotNull [] validateSizedRows(String[]... rows) {
        return rows;
    }
}

@Introspected
class Bar {

    @NotNull
    private String prop;

    @NotNull
    public String getProp() {
        return prop;
    }

    public void setProp(@NotNull String prop) {
        this.prop = prop;
    }
}
