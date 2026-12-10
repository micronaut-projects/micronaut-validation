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

import io.micronaut.core.annotation.AnnotationValue;
import io.micronaut.core.annotation.Internal;
import io.micronaut.reflection.ReflectionAnnotations;
import io.micronaut.validation.validator.ReflectionSupport;
import io.micronaut.validation.validator.constraints.ConstraintContainers;
import io.micronaut.validation.validator.constraints.ConstraintValidatorTargetResolver;
import jakarta.validation.Constraint;
import jakarta.validation.ConstraintDeclarationException;
import jakarta.validation.ConstraintDefinitionException;
import jakarta.validation.ConstraintTarget;
import jakarta.validation.OverridesAttribute;
import jakarta.validation.constraintvalidation.ValidationTarget;
import jakarta.validation.groups.Default;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The constraints a constraint composes, read off its annotation type: the composing annotations of the type,
 * the ones a repeatable container holds included, with the attributes the composed constraint overrides
 * through {@link OverridesAttribute}, its groups and payload, and the validators of each resolved.
 *
 * @author Denis Stepanov
 * @since 5.3.0
 */
@Internal
final class ReflectedComposition {

    private static final String ATTRIBUTE_VALIDATION_APPLIES_TO = "validationAppliesTo";
    private static final String ATTRIBUTE_GROUPS = "groups";
    private static final String ATTRIBUTE_PAYLOAD = "payload";

    private ReflectedComposition() {
    }

    /**
     * Checks the rules only the declared form of a constraint type answers, by reading the composition the
     * way a constraint without a retained tree is read: composing a constraint both directly and inside its
     * container, and an override naming a member or an occurrence the composing constraint does not have.
     *
     * @param reflectionSupport     The access provider reading the constraint types
     * @param constraintType        The composed constraint type
     * @param parentAnnotationValue The occurrence of the composed constraint
     */
    static void checkDeclaredComposition(ReflectionSupport reflectionSupport, Class<? extends Annotation> constraintType, AnnotationValue<? extends Annotation> parentAnnotationValue) {
        composingConstraints(reflectionSupport, constraintType, parentAnnotationValue);
    }

    static List<ReflectionSupport.ComposingConstraint> composingConstraints(ReflectionSupport reflectionSupport,
        Class<? extends Annotation> constraintType,
        AnnotationValue<? extends Annotation> parentAnnotationValue) {
        List<ComposingAnnotation> composingAnnotations = composingAnnotations(constraintType);
        checkCompositionTargets(reflectionSupport, constraintType, composingAnnotations);
        List<ReflectionSupport.ComposingConstraint> composingConstraints = new ArrayList<>();
        for (ComposingAnnotation annotation : composingAnnotations) {
            composingConstraints.add(composingConstraint(reflectionSupport, annotation, constraintType, parentAnnotationValue, composingAnnotations));
        }
        return List.copyOf(composingConstraints);
    }

    /**
     * A composed constraint and the constraints composing it share a validation target: generic, cross-parameter
     * or both.
     */
    private static void checkCompositionTargets(ReflectionSupport reflectionSupport, Class<? extends Annotation> parentType, List<ComposingAnnotation> composingAnnotations) {
        if (composingAnnotations.isEmpty()) {
            return;
        }
        Set<ValidationTarget> common = EnumSet.copyOf(ConstraintValidatorTargetResolver.constraintTargets(reflectionSupport, parentType));
        for (ComposingAnnotation composingAnnotation : composingAnnotations) {
            common.retainAll(ConstraintValidatorTargetResolver.constraintTargets(reflectionSupport, composingAnnotation.annotation().annotationType()));
            if (common.isEmpty()) {
                throw new ConstraintDefinitionException("Composing constraints must share a validation target with the composed constraint: " + parentType.getName());
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static ReflectionSupport.ComposingConstraint composingConstraint(
        ReflectionSupport reflectionSupport,
        ComposingAnnotation composingAnnotation,
        Class<? extends Annotation> parentType,
        AnnotationValue<? extends Annotation> parentAnnotationValue,
        List<ComposingAnnotation> composingAnnotations) {
        Annotation annotation = composingAnnotation.annotation();
        Class<? extends Annotation> annotationType = annotation.annotationType();
        Map<CharSequence, Object> values = ReflectionAnnotations.values(annotation);
        applyOverrides(annotationType, composingAnnotation.constraintIndex(), parentType, parentAnnotationValue, values, composingAnnotations);
        // the target of the composed constraint applies to the composing ones declaring one
        ConstraintTarget validationAppliesTo = parentAnnotationValue.enumValue(ATTRIBUTE_VALIDATION_APPLIES_TO, ConstraintTarget.class).orElse(ConstraintTarget.IMPLICIT);
        if (validationAppliesTo != ConstraintTarget.IMPLICIT && hasMember(annotationType, ATTRIBUTE_VALIDATION_APPLIES_TO)) {
            values.put(ATTRIBUTE_VALIDATION_APPLIES_TO, validationAppliesTo);
        }
        Class<?>[] parentGroups = parentAnnotationValue.classValues(ATTRIBUTE_GROUPS);
        values.put(ATTRIBUTE_GROUPS, parentGroups.length == 0 ? new Class<?>[]{Default.class} : parentGroups);
        values.put(ATTRIBUTE_PAYLOAD, parentAnnotationValue.classValues(ATTRIBUTE_PAYLOAD));
        AnnotationValue<Annotation> annotationValue = (AnnotationValue<Annotation>) ConstraintContainers.withValidators(
            reflectionSupport,
            new AnnotationValue<>(annotationType.getName(), values, ReflectionAnnotations.defaultValues(annotationType)),
            annotationType
        );
        return new ReflectionSupport.ComposingConstraint(annotationType, annotationValue);
    }

    private static void applyOverrides(
        Class<? extends Annotation> composingType,
        int composingConstraintIndex,
        Class<? extends Annotation> parentType,
        AnnotationValue<? extends Annotation> parentAnnotationValue,
        Map<CharSequence, Object> values,
        List<ComposingAnnotation> composingAnnotations) {
        Map<String, Object> parentAttributes = attributes(parentAnnotationValue);
        // the members of this occurrence already overridden: two overrides of one member are a definition error
        Set<String> overridden = new HashSet<>();
        for (Method method : parentType.getDeclaredMethods()) {
            List<OverridesAttribute> declared = new ArrayList<>();
            OverridesAttribute override = method.getAnnotation(OverridesAttribute.class);
            if (override != null) {
                declared.add(override);
            }
            OverridesAttribute.List overrides = method.getAnnotation(OverridesAttribute.List.class);
            if (overrides != null) {
                declared.addAll(List.of(overrides.value()));
            }
            for (OverridesAttribute candidate : declared) {
                checkOverrideTarget(method, candidate, composingAnnotations);
            }
            Object value = parentAttributes.get(method.getName());
            if (value == null) {
                continue;
            }
            for (OverridesAttribute candidate : declared) {
                applyOverride(composingType, composingConstraintIndex, values, method, value, candidate, composingAnnotations, overridden);
            }
        }
    }

    /** An override names a constraint the type is composed of, at a valid index. */
    private static void checkOverrideTarget(Method method, OverridesAttribute override, List<ComposingAnnotation> composingAnnotations) {
        if (override.constraintIndex() < -1) {
            throw new ConstraintDefinitionException("Invalid constraintIndex " + override.constraintIndex() + " overriding "
                + override.constraint().getName() + " in " + method.getDeclaringClass().getName());
        }
        if (composingAnnotations.stream().noneMatch(annotation -> annotation.annotation().annotationType() == override.constraint())) {
            throw new ConstraintDefinitionException("The member " + method.getDeclaringClass().getName() + "." + method.getName()
                + " overrides an attribute of " + override.constraint().getName() + ", which the constraint is not composed of");
        }
    }

    private static void applyOverride(
        Class<? extends Annotation> composingType,
        int composingConstraintIndex,
        Map<CharSequence, Object> values,
        Method method,
        Object value,
        OverridesAttribute override,
        List<ComposingAnnotation> composingAnnotations,
        Set<String> overridden) {
        if (override.constraint() != composingType) {
            return;
        }
        long occurrences = composingAnnotations.stream().filter(annotation -> annotation.annotation().annotationType() == composingType).count();
        if (override.constraintIndex() >= occurrences) {
            throw new ConstraintDefinitionException("Invalid constraintIndex " + override.constraintIndex() + " overriding " + composingType.getName() + " in " + method.getDeclaringClass().getName());
        }
        if (override.constraintIndex() == -1 || override.constraintIndex() == composingConstraintIndex) {
            String name = override.name().isEmpty() ? method.getName() : override.name();
            checkOverride(method, composingType, name);
            if (!overridden.add(name)) {
                throw new ConstraintDefinitionException("The member " + composingType.getName() + "." + name
                    + " is overridden more than once in " + method.getDeclaringClass().getName());
            }
            values.put(name, value);
        }
    }

    /** An overriding member has the type of the member it overrides. */
    private static void checkOverride(Method method, Class<? extends Annotation> composingType, String memberName) {
        Method member;
        try {
            member = composingType.getDeclaredMethod(memberName);
        } catch (NoSuchMethodException e) {
            throw new ConstraintDefinitionException("Cannot override the missing member " + composingType.getName() + "." + memberName + " from " + method.getDeclaringClass().getName(), e);
        }
        // the declared types, not the value: an empty array or a constant of another type fits no other member
        if (!method.getReturnType().equals(member.getReturnType())) {
            throw new ConstraintDefinitionException("The member " + method.getDeclaringClass().getName() + "." + method.getName() + " does not have the type of " + composingType.getName() + "." + memberName);
        }
    }

    private static boolean hasMember(Class<? extends Annotation> annotationType, String memberName) {
        for (Method method : annotationType.getDeclaredMethods()) {
            if (method.getName().equals(memberName) && method.getParameterCount() == 0) {
                return true;
            }
        }
        return false;
    }

    private static List<ComposingAnnotation> composingAnnotations(Class<? extends Annotation> constraintType) {
        List<ComposingAnnotation> composingAnnotations = new ArrayList<>();
        Map<Class<? extends Annotation>, Integer> constraintIndexes = new LinkedHashMap<>();
        Set<Class<? extends Annotation>> direct = new LinkedHashSet<>();
        Set<Class<? extends Annotation>> contained = new LinkedHashSet<>();
        for (Annotation annotation : constraintType.getDeclaredAnnotations()) {
            Class<? extends Annotation> annotationType = annotation.annotationType();
            if (annotationType.isAnnotationPresent(Constraint.class)) {
                if (contained.contains(annotationType)) {
                    throw new ConstraintDeclarationException("A constraint composes " + annotationType.getName() + " both directly and in a container: " + constraintType.getName());
                }
                direct.add(annotationType);
                int constraintIndex = constraintIndexes.merge(annotationType, 0, (previous, ignored) -> previous + 1);
                composingAnnotations.add(new ComposingAnnotation(annotation, constraintIndex));
                continue;
            }
            for (Annotation repeatedAnnotation : repeatedConstraintAnnotations(annotation)) {
                Class<? extends Annotation> repeatedAnnotationType = repeatedAnnotation.annotationType();
                if (direct.contains(repeatedAnnotationType)) {
                    throw new ConstraintDeclarationException("A constraint composes " + repeatedAnnotationType.getName() + " both directly and in a container: " + constraintType.getName());
                }
                contained.add(repeatedAnnotationType);
                int constraintIndex = constraintIndexes.merge(repeatedAnnotationType, 0, (previous, ignored) -> previous + 1);
                composingAnnotations.add(new ComposingAnnotation(repeatedAnnotation, constraintIndex));
            }
        }
        return composingAnnotations;
    }

    private static Map<String, Object> attributes(AnnotationValue<? extends Annotation> annotationValue) {
        Map<String, Object> attributes = new LinkedHashMap<>();
        annotationValue.getValues().forEach((key, value) -> attributes.put(key.toString(), value));
        Map<CharSequence, Object> defaultValues = annotationValue.getDefaultValues();
        if (defaultValues != null) {
            defaultValues.forEach((key, value) -> attributes.putIfAbsent(key.toString(), value));
        }
        return attributes;
    }

    /** The constraints a repeatable container composes: the annotations the container holds that are constraints. */
    private static List<Annotation> repeatedConstraintAnnotations(Annotation annotation) {
        List<Annotation> constraints = new ArrayList<>();
        for (Annotation repeatedAnnotation : ReflectionAnnotations.contained(annotation)) {
            if (repeatedAnnotation.annotationType().isAnnotationPresent(Constraint.class)) {
                constraints.add(repeatedAnnotation);
            }
        }
        return constraints;
    }

    private record ComposingAnnotation(
        Annotation annotation,
        int constraintIndex
    ) {
    }
}
