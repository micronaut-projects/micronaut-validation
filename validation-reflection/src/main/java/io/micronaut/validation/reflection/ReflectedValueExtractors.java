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
package io.micronaut.validation.reflection;

import io.micronaut.core.annotation.AnnotationMetadata;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.type.Argument;
import io.micronaut.inject.annotation.AnnotationMetadataHierarchy;
import io.micronaut.reflection.ReflectionAnnotations;
import io.micronaut.reflection.ReflectionArguments;
import jakarta.validation.valueextraction.ValueExtractor;
import jakarta.validation.valueextraction.ValueExtractorDefinitionException;

import java.lang.reflect.AnnotatedParameterizedType;
import java.lang.reflect.AnnotatedType;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The {@code ValueExtractor} signature a class declares, for an extractor the specification API hands over as
 * an instance. Nothing generated describes an instance registered at runtime, so its class is read.
 *
 * @since 5.3.0
 */
@Internal
final class ReflectedValueExtractors {

    private ReflectedValueExtractors() {
    }

    /**
     * The argument describing the extractor: the signature its class declares, with the annotations of that
     * signature and of the class itself.
     *
     * @param extractorType The class of the extractor instance
     * @return The argument
     */
    static Argument<?> argumentOf(Class<?> extractorType) {
        List<Signature> signatures = new ArrayList<>();
        collectSignatures(signatures, extractorType, Map.of(), new HashSet<>());
        // the same signature reached twice, through a diamond or a redeclared interface, is one signature
        List<Signature> distinct = new ArrayList<>();
        for (Signature signature : signatures) {
            if (distinct.stream().noneMatch(other -> other.extracted().getType().equals(signature.extracted().getType()))) {
                distinct.add(signature);
            }
        }
        if (distinct.size() != 1) {
            throw new ValueExtractorDefinitionException("Expected one ValueExtractor signature on " + extractorType.getName()
                + ", found: " + distinct.stream().map(signature -> signature.extracted().getType().getTypeName()).toList());
        }
        Argument<?> argument = Argument.of(ValueExtractor.class, ReflectionArguments.of(distinct.get(0).extracted()));
        AnnotationMetadata declared = ReflectionAnnotations.metadataOf(extractorType);
        if (declared.isEmpty()) {
            return argument;
        }
        return Argument.of(
            argument.getType(),
            new AnnotationMetadataHierarchy(argument.getAnnotationMetadata(), declared),
            argument.getTypeParameters());
    }

    /**
     * Collects the {@code ValueExtractor} signatures of a type and its super types, a type variable of a generic
     * base extractor bound to the type argument a subclass gives it.
     */
    private static void collectSignatures(List<Signature> signatures, Class<?> type,
                                          Map<TypeVariable<?>, AnnotatedType> bindings, Set<Class<?>> visited) {
        if (!ValueExtractor.class.isAssignableFrom(type) || !visited.add(type)) {
            return;
        }
        AnnotatedType superClass = type.getAnnotatedSuperclass();
        if (superClass != null && !Object.class.equals(erasureOf(superClass.getType()))) {
            Class<?> superType = erasureOf(superClass.getType());
            collectSignatures(signatures, superType, bind(superType, superClass, bindings), visited);
        }
        for (AnnotatedType annotatedInterface : type.getAnnotatedInterfaces()) {
            Class<?> implemented = erasureOf(annotatedInterface.getType());
            if (ValueExtractor.class.equals(implemented)) {
                if (annotatedInterface instanceof AnnotatedParameterizedType parameterized
                    && parameterized.getAnnotatedActualTypeArguments().length == 1) {
                    signatures.add(new Signature(resolve(parameterized.getAnnotatedActualTypeArguments()[0], bindings)));
                } else {
                    throw new ValueExtractorDefinitionException("The extractor " + type.getName() + " implements the raw ValueExtractor type");
                }
            } else {
                collectSignatures(signatures, implemented, bind(implemented, annotatedInterface, bindings), visited);
            }
        }
    }

    /** The bindings of the type variables of a super type, from the type arguments a subtype gives it. */
    private static Map<TypeVariable<?>, AnnotatedType> bind(Class<?> superType, AnnotatedType reference,
                                                           Map<TypeVariable<?>, AnnotatedType> bindings) {
        if (!(reference instanceof AnnotatedParameterizedType parameterized)) {
            return Map.of();
        }
        TypeVariable<?>[] variables = superType.getTypeParameters();
        AnnotatedType[] arguments = parameterized.getAnnotatedActualTypeArguments();
        Map<TypeVariable<?>, AnnotatedType> bound = new HashMap<>();
        for (int i = 0; i < variables.length && i < arguments.length; i++) {
            bound.put(variables[i], resolve(arguments[i], bindings));
        }
        return bound;
    }

    private static AnnotatedType resolve(AnnotatedType type, Map<TypeVariable<?>, AnnotatedType> bindings) {
        if (type.getType() instanceof TypeVariable<?> variable) {
            AnnotatedType bound = bindings.get(variable);
            if (bound != null) {
                return bound;
            }
        }
        return type;
    }

    /**
     * A {@code ValueExtractor} signature.
     *
     * @param extracted The type argument of {@code ValueExtractor}: the extracted container type
     */
    private record Signature(AnnotatedType extracted) {
    }

    private static Class<?> erasureOf(Type type) {
        if (type instanceof Class<?> classType) {
            return classType;
        }
        if (type instanceof ParameterizedType parameterizedType) {
            return erasureOf(parameterizedType.getRawType());
        }
        if (type instanceof GenericArrayType) {
            return Object[].class;
        }
        if (type instanceof WildcardType wildcardType) {
            return erasureOf(wildcardType.getUpperBounds()[0]);
        }
        throw new IllegalArgumentException("Unknown type: " + type);
    }
}
