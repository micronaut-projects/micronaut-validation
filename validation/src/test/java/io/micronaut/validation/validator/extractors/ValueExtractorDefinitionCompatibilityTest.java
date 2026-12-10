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
package io.micronaut.validation.validator.extractors;

import io.micronaut.core.type.Argument;
import jakarta.validation.valueextraction.ValueExtractor;
import jakarta.validation.valueextraction.ValueExtractorDefinitionException;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ValueExtractorDefinitionCompatibilityTest {

    private static final ValueExtractor<Optional<?>> EXTRACTOR = (value, receiver) -> receiver.value(null, value.orElse(null));

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Argument<ValueExtractor<Optional<?>>> signature() {
        // a single type argument, without @ExtractedValue
        return (Argument) Argument.of(ValueExtractor.class, Argument.of(Optional.class, Argument.OBJECT_ARGUMENT));
    }

    @Test
    void thePublicConstructorKeepsExtractingTheSingleTypeArgument() {
        var definition = new ValueExtractorDefinition<>(signature(), EXTRACTOR);
        assertEquals(Optional.class, definition.containerType());
        assertEquals(0, definition.typeArgumentIndex());
    }

    @Test
    void theStrictDefinitionRequiresExtractedValue() {
        assertThrows(ValueExtractorDefinitionException.class, () -> new ValueExtractorDefinition<>(signature(), EXTRACTOR, false));
    }
}
