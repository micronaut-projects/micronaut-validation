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
package io.micronaut.validation.validator;

import io.micronaut.core.annotation.Internal;
import io.micronaut.validation.validator.extractors.DefaultValueExtractors;
import io.micronaut.validation.validator.extractors.ValueExtractorDefinition;
import io.micronaut.validation.validator.extractors.ValueExtractorRegistry;
import jakarta.validation.ConstraintDeclarationException;
import jakarta.validation.valueextraction.ValueExtractorDeclarationException;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The extractors of a validator context over a registry it cannot copy: the extractors the context registers are
 * kept here, so that they stay out of the factory's registry and of the other contexts. One replaces the inherited
 * extractor of the same container type and type argument; otherwise the maximally specific extractor of each type
 * argument is selected among both, as the registry of the factory selects them.
 *
 * @author Denis Stepanov
 * @since 5.3.0
 */
@Internal
final class ContextValueExtractorRegistry implements ValueExtractorRegistry {

    private final ValueExtractorRegistry inherited;
    private final List<ValueExtractorDefinition<?>> registered = new CopyOnWriteArrayList<>();

    ContextValueExtractorRegistry(ValueExtractorRegistry inherited) {
        this.inherited = inherited;
    }

    /**
     * A copy holding the extractors the source registered so far, over the same inherited registry: a validator
     * created from a context keeps the extractors of that moment.
     *
     * @return The copy
     */
    ContextValueExtractorRegistry snapshot() {
        ContextValueExtractorRegistry copy = new ContextValueExtractorRegistry(inherited);
        copy.registered.addAll(registered);
        return copy;
    }

    @Override
    public <T> void addValueExtractor(ValueExtractorDefinition<T> valueExtractorDefinition) {
        add(valueExtractorDefinition, false);
    }

    @Override
    public <T> void replaceValueExtractor(ValueExtractorDefinition<T> valueExtractorDefinition) {
        add(valueExtractorDefinition, true);
    }

    private synchronized void add(ValueExtractorDefinition<?> definition, boolean replace) {
        boolean duplicate = registered.stream().anyMatch(existing -> sameSlot(existing, definition));
        if (duplicate && !replace) {
            throw new ValueExtractorDeclarationException("Value extractor with this type and type argument is already defined!");
        }
        registered.removeIf(existing -> sameSlot(existing, definition));
        registered.add(definition);
    }

    @Override
    public <T> List<ValueExtractorDefinition<T>> findValueExtractors(Class<T> targetType) {
        return merge(targetType, () -> inherited.findValueExtractors(targetType), ValueExtractorDefinition::typeArgumentIndex);
    }

    @Override
    public <T> List<ValueExtractorDefinition<T>> findValueExtractors(Class<T> targetType,
                                                                     Function<ValueExtractorDefinition<?>, @Nullable Integer> declaredTypeArgument) {
        return merge(targetType, () -> inherited.findValueExtractors(targetType, declaredTypeArgument), declaredTypeArgument);
    }

    @SuppressWarnings("unchecked")
    private <T> List<ValueExtractorDefinition<T>> merge(Class<T> targetType,
                                                        Supplier<List<ValueExtractorDefinition<T>>> inheritedSelection,
                                                        Function<ValueExtractorDefinition<?>, @Nullable Integer> declaredTypeArgument) {
        // an extractor of the context replaces only the inherited one of the same container type and type argument
        Map<ExtractorKey, ValueExtractorDefinition<?>> candidates = new LinkedHashMap<>();
        for (ValueExtractorDefinition<?> definition : registered) {
            if (definition.containerType().isAssignableFrom(targetType)) {
                candidates.putIfAbsent(ExtractorKey.of(definition), definition);
            }
        }
        if (candidates.isEmpty()) {
            return inheritedSelection.get();
        }
        // every inherited candidate, not the inherited selection: extractors the inherited registry finds ambiguous
        // may not be, with a more specific one of the context
        List<? extends ValueExtractorDefinition<?>> inheritedDefinitions = inherited instanceof DefaultValueExtractors defaults
            ? defaults.findCandidateValueExtractors(targetType)
            : inheritedSelection.get();
        for (ValueExtractorDefinition<?> definition : inheritedDefinitions) {
            candidates.putIfAbsent(ExtractorKey.of(definition), definition);
        }
        // then the maximally specific extractor per type argument, as the registry of the factory selects them
        Map<Integer, List<ValueExtractorDefinition<?>>> byTypeArgument = new LinkedHashMap<>();
        for (ValueExtractorDefinition<?> candidate : candidates.values()) {
            byTypeArgument.computeIfAbsent(declaredTypeArgument.apply(candidate), ignored -> new ArrayList<>()).add(candidate);
        }
        List<ValueExtractorDefinition<T>> selected = new ArrayList<>(byTypeArgument.size());
        for (List<ValueExtractorDefinition<?>> definitions : byTypeArgument.values()) {
            List<ValueExtractorDefinition<?>> mostSpecific = definitions.stream()
                .filter(candidate -> definitions.stream().noneMatch(other -> isStrictlyMoreSpecific(other, candidate)))
                .toList();
            if (mostSpecific.size() > 1) {
                throw new ConstraintDeclarationException("There are multiple maximally specific value extractors for " + targetType.getName());
            }
            selected.add((ValueExtractorDefinition<T>) mostSpecific.get(0));
        }
        return List.copyOf(selected);
    }

    private static boolean isStrictlyMoreSpecific(ValueExtractorDefinition<?> possibleMoreSpecific,
                                                  ValueExtractorDefinition<?> possibleLessSpecific) {
        // two extractors of the same container type, of type arguments mapped to the same one, are ambiguous
        return !possibleLessSpecific.containerType().equals(possibleMoreSpecific.containerType())
            && possibleLessSpecific.containerType().isAssignableFrom(possibleMoreSpecific.containerType());
    }

    private static boolean sameSlot(ValueExtractorDefinition<?> left, ValueExtractorDefinition<?> right) {
        return left.containerType().equals(right.containerType())
            && Objects.equals(left.typeArgumentIndex(), right.typeArgumentIndex());
    }

    private record ExtractorKey(Class<?> containerType, @Nullable Integer typeArgumentIndex) {
        static ExtractorKey of(ValueExtractorDefinition<?> definition) {
            return new ExtractorKey(definition.containerType(), definition.typeArgumentIndex());
        }
    }
}
