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

import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.constraints.Size;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * A constraint written on a qualified component type is the component's own, even when the declaration has a
 * constraint of the same type: javac copies no declaration annotation to a qualified type.
 */
@MicronautTest
class QualifiedArrayComponentTest {

    @Inject
    QualifiedNames qualifiedNames;

    @Test
    void elementsAreValidatedAgainstTheConstraintsOfTheQualifiedComponent() {
        assertArrayEquals(new String[] {"abc", "def"}, qualifiedNames.names("abc", "def"));

        ConstraintViolationException e = assertThrows(ConstraintViolationException.class, () -> qualifiedNames.names("abc", "de"));
        assertEquals(1, e.getConstraintViolations().size());
        assertEquals("names.<return value>[1]<array element>: size must be between 3 and 2147483647", e.getMessage());

        e = assertThrows(ConstraintViolationException.class, () -> qualifiedNames.names("abc", "   "));
        assertEquals(1, e.getConstraintViolations().size());
        assertEquals("names.<return value>[1]<array element>: must not be blank", e.getMessage());
    }

    @Test
    void theDeclarationConstraintAppliesToTheArray() {
        ConstraintViolationException e = assertThrows(ConstraintViolationException.class, () -> qualifiedNames.names("abc"));
        assertEquals(1, e.getConstraintViolations().size());
        ConstraintViolation<?> violation = e.getConstraintViolations().iterator().next();
        assertEquals("names.<return value>: size must be between 2 and 2147483647", e.getMessage());
        assertEquals("names.<return value>", violation.getPropertyPath().toString());
    }

    @Singleton
    @Validated
    static class QualifiedNames {

        public @Size(min = 2) java.lang.@Size(min = 3) @NonBlankElement String[] names(String... names) {
            return names;
        }
    }
}
