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

import io.micronaut.core.annotation.AnnotationUtil;
import io.micronaut.core.annotation.AnnotationValue;
import org.jspecify.annotations.Nullable;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * The comparison of annotation values that tells javac's copies of a declaration's annotations from those written on
 * an array's component type and those inherited: by annotation type and by the value of each member, matched by name,
 * a member left out having its default value, as {@code @Size(max = 2, min = 1)} is {@code @Size(min = 1, max = 2)}
 * and {@code @Size(min = 0, max = 2)} is {@code @Size(max = 2)}. The elements of an array-valued member keep their order.
 * {@link JavacDeclarationCopies} compares javac's annotations the same way.
 */
final class AnnotationValues {

    private AnnotationValues() {
    }

    /**
     * Whether two annotation values are the same annotation with the same members.
     *
     * @param value An annotation value
     * @param other Another
     * @return Whether they are the same
     */
    static boolean same(AnnotationValue<?> value, AnnotationValue<?> other) {
        if (!value.getAnnotationName().equals(other.getAnnotationName())) {
            return false;
        }
        Set<String> members = new HashSet<>();
        addMembers(value, members);
        addMembers(other, members);
        for (String member : members) {
            if (!sameMember(member(value, member), member(other, member))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Whether a list holds an annotation value the same as the given one.
     *
     * @param values The values
     * @param value The value
     * @return Whether the list holds the same
     */
    static boolean containsSame(List<? extends AnnotationValue<?>> values, AnnotationValue<?> value) {
        for (AnnotationValue<?> candidate : values) {
            if (same(candidate, value)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Removes from a list the annotation values the same as any of the given ones.
     *
     * @param values The values to remove from
     * @param removed The values to remove
     */
    static void removeSame(List<? extends AnnotationValue<?>> values, List<? extends AnnotationValue<?>> removed) {
        values.removeIf(value -> containsSame(removed, value));
    }

    private static void addMembers(AnnotationValue<?> value, Set<String> members) {
        value.getValues().keySet().forEach(member -> members.add(member.toString()));
        Map<CharSequence, Object> defaults = value.getDefaultValues();
        if (defaults != null) {
            defaults.keySet().forEach(member -> members.add(member.toString()));
        }
    }

    private static @Nullable Object member(AnnotationValue<?> value, String member) {
        Object written = value.getValues().get(member);
        if (written != null) {
            return written;
        }
        Map<CharSequence, Object> defaults = value.getDefaultValues();
        return defaults != null ? defaults.get(member) : null;
    }

    private static boolean sameMember(@Nullable Object value, @Nullable Object other) {
        if (value instanceof AnnotationValue<?> annotation && other instanceof AnnotationValue<?> otherAnnotation) {
            return same(annotation, otherAnnotation);
        }
        if (value instanceof AnnotationValue<?>[] annotations && other instanceof AnnotationValue<?>[] otherAnnotations) {
            if (annotations.length != otherAnnotations.length) {
                return false;
            }
            for (int i = 0; i < annotations.length; i++) {
                if (!same(annotations[i], otherAnnotations[i])) {
                    return false;
                }
            }
            return true;
        }
        if (value == null || other == null) {
            return Objects.equals(value, other);
        }
        return AnnotationUtil.areEqual(value, other);
    }
}
