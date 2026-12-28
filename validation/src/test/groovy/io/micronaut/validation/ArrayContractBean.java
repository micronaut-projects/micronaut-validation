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

import jakarta.inject.Singleton;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;

@Singleton
class ArrayContractBean implements ArrayContract {

    @Override
    public String[][] rows(String[]... rows) {
        return rows;
    }

    @Override
    public void acceptRows(String[][] rows) {
    }

    @Override
    @SuppressWarnings("unchecked")
    public List<String>[] nameLists(String... names) {
        List<String>[] lists = new List[names.length];
        for (int i = 0; i < names.length; i++) {
            lists[i] = List.of(names[i]);
        }
        return lists;
    }

    @Override
    public String[] names(String... names) {
        return names;
    }

    @Override
    public void acceptNames(String[] names) {
    }

    @Override
    public String[][] objectRows(String[]... rows) {
        return rows;
    }

    @Override
    public String[] @Size(max = 4) [] sizedRows(String[]... rows) {
        return rows;
    }

    @Override
    public String[][] objectArrays(String[]... rows) {
        return rows;
    }

    @Override
    public String[][] cloneableRows(String[]... rows) {
        return rows;
    }

    @Override
    @SuppressWarnings("unchecked")
    public List<String>[] nonEmptyLists(String... names) {
        return new List[] {List.of(), List.of(names)};
    }

    @Override
    public void acceptNonEmptyLists(List<String>[] lists) {
    }

    @Override
    @SuppressWarnings("unchecked")
    public @NotEmpty List<String>[] constrainedLists(String... names) {
        return names.length == 0 ? new List[0] : new List[] {List.of(), List.of(names)};
    }

    @Override
    public @Size(min = 3) List<String>[] boundedLists(int... sizes) {
        return lists(sizes);
    }

    @Override
    public ArrayPerson[] people(String name) {
        return new ArrayPerson[] {new ArrayPerson(name)};
    }

    @Override
    public void acceptPeople(ArrayPerson[] people) {
    }

    @Override
    public @Size(min = 1) @Size(max = 2) List<String>[] maxLists(int... sizes) {
        return lists(sizes);
    }

    @Override
    public @Size(max = 2) @Size(min = 1) List<String>[] reversedMaxLists(int... sizes) {
        return lists(sizes);
    }

    @Override
    public @Size(min = 1) @Size(max = 2) List<String>[] minLists(int... sizes) {
        return lists(sizes);
    }

    @Override
    public @Size(max = 2) @Size(min = 1) List<String>[] reversedMinLists(int... sizes) {
        return lists(sizes);
    }

    @SuppressWarnings("unchecked")
    private static List<String>[] lists(int... sizes) {
        List<String>[] lists = new List[sizes.length];
        for (int i = 0; i < sizes.length; i++) {
            lists[i] = java.util.Collections.nCopies(sizes[i], "a");
        }
        return lists;
    }
}
