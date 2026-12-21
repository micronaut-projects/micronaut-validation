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

import io.micronaut.core.annotation.Internal;
import io.micronaut.validation.validator.ReflectionSupport;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Extractor-variable indexes from core's generic hierarchy resolution.
 *
 * @since 5.3.0
 */
@Internal
final class ReflectionGenericArguments {
    private ReflectionGenericArguments() {
    }

    /**
     * Which of a type's own type variables it passes as a type argument of a generic super type, as the generated
     * introspection of the type answers it.
     *
     * @param type The type
     * @param superType The generic super type
     * @param index The type argument of the super type
     * @return The index of the type variable, {@link ReflectionSupport#BOUND_TYPE_ARGUMENT} if the type binds the
     * argument, {@link ReflectionSupport#UNDESCRIBED_TYPE_ARGUMENT} if the hierarchy does not tell
     */
    static int declaredTypeArgumentIndex(Class<?> type, Class<?> superType, int index) {
        TypeVariable<?>[] superVariables = superType.getTypeParameters();
        if (index < 0 || index >= superVariables.length) {
            return ReflectionSupport.UNDESCRIBED_TYPE_ARGUMENT;
        }
        if (type == superType) {
            return index;
        }
        // the variables bound along the path from the type to the super type, by identity rather than by name: a
        // raw super type binds nothing, and a variable of an enclosing class is none of the type's own
        Map<TypeVariable<?>, Type> bindings = new HashMap<>();
        if (!bindPath(type, superType, bindings, new HashSet<>())) {
            return ReflectionSupport.UNDESCRIBED_TYPE_ARGUMENT;
        }
        Type resolved = bindings.get(superVariables[index]);
        if (!(resolved instanceof TypeVariable<?> variable) || variable.getGenericDeclaration() != type) {
            // a type, a wildcard, a variable of another declaration, or an argument a raw reference erased
            return ReflectionSupport.BOUND_TYPE_ARGUMENT;
        }
        TypeVariable<?>[] own = type.getTypeParameters();
        for (int i = 0; i < own.length; i++) {
            if (own[i].equals(variable)) {
                return i;
            }
        }
        return ReflectionSupport.BOUND_TYPE_ARGUMENT;
    }

    /** Binds the variables of the super types along a path from the type to the super type, if there is one. */
    private static boolean bindPath(Class<?> type, Class<?> superType, Map<TypeVariable<?>, Type> bindings, Set<Class<?>> visited) {
        if (type == superType) {
            return true;
        }
        if (!superType.isAssignableFrom(type) || !visited.add(type)) {
            return false;
        }
        List<Type> supers = new ArrayList<>();
        if (type.getGenericSuperclass() != null) {
            supers.add(type.getGenericSuperclass());
        }
        supers.addAll(List.of(type.getGenericInterfaces()));
        for (Type reference : supers) {
            Class<?> raw = reference instanceof ParameterizedType parameterized ? (Class<?>) parameterized.getRawType()
                : reference instanceof Class<?> c ? c : null;
            if (raw == null || !superType.isAssignableFrom(raw)) {
                continue;
            }
            Map<TypeVariable<?>, Type> step = new HashMap<>(bindings);
            if (reference instanceof ParameterizedType parameterized) {
                TypeVariable<?>[] variables = raw.getTypeParameters();
                Type[] arguments = parameterized.getActualTypeArguments();
                for (int i = 0; i < variables.length && i < arguments.length; i++) {
                    Type argument = arguments[i];
                    step.put(variables[i], argument instanceof TypeVariable<?> v && bindings.containsKey(v) ? bindings.get(v) : argument);
                }
            }
            if (bindPath(raw, superType, step, visited)) {
                bindings.putAll(step);
                return true;
            }
        }
        return false;
    }
}
