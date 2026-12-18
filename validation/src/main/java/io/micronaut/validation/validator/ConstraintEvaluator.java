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
package io.micronaut.validation.validator;

import io.micronaut.core.annotation.AnnotationMetadata;
import io.micronaut.core.annotation.AnnotationValue;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.type.Argument;
import io.micronaut.validation.validator.constraints.ConstraintContainers;
import io.micronaut.validation.validator.constraints.ConstraintValidator;
import io.micronaut.validation.validator.constraints.ConstraintValidatorContext;
import io.micronaut.validation.validator.constraints.ConstraintValidatorRegistry;
import io.micronaut.validation.validator.constraints.ConstraintValidatorTargetResolver;
import io.micronaut.validation.validator.messages.DefaultMessageInterpolatorContext;
import io.micronaut.validation.validator.metadata.ValidationMetadataSupport;
import jakarta.validation.ConstraintDefinitionException;
import jakarta.validation.ConstraintTarget;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.MessageInterpolator;
import jakarta.validation.UnexpectedTypeException;
import jakarta.validation.ValidationException;
import jakarta.validation.metadata.ConstraintDescriptor;
import org.jspecify.annotations.Nullable;

import java.lang.annotation.Annotation;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Evaluates the constraints of an element: resolves their validators, runs them and reports the violations.
 *
 * @since 5.3.0
 */
@Internal
final class ConstraintEvaluator {

    private static final int MAX_CACHED_CONSTRAINTS = 16 * 1024;

    private final ReflectionSupport reflectionSupport;
    private final ConstraintValidatorRegistry constraintValidatorRegistry;
    private final ConstraintValidatorOverrides validatorOverrides;
    private final ConstraintValidatorInstances validatorInstances;
    private final ValidatorDeclarations declarations;
    private final MessageInterpolator messageInterpolator;
    // The constraints of an element, by its metadata: the metadata of the walked elements is prepared once and an
    // annotation metadata does not override equals, so the keys compare by identity and are few. Dropped whole past MAX_CACHED_CONSTRAINTS rather than copied on insert.
    private final ConcurrentMap<AnnotationMetadata, List<DefaultConstraintDescriptor<Annotation>>> constraintCache =
        new ConcurrentHashMap<>();

    ConstraintEvaluator(ReflectionSupport reflectionSupport,
                        ConstraintValidatorRegistry constraintValidatorRegistry,
                        ConstraintValidatorOverrides validatorOverrides,
                        ConstraintValidatorInstances validatorInstances,
                        ValidatorDeclarations declarations,
                        MessageInterpolator messageInterpolator) {
        this.reflectionSupport = reflectionSupport;
        this.constraintValidatorRegistry = constraintValidatorRegistry;
        this.validatorOverrides = validatorOverrides;
        this.validatorInstances = validatorInstances;
        this.declarations = declarations;
        this.messageInterpolator = messageInterpolator;
    }

    void clear() {
        constraintCache.clear();
    }

    /**
     * Validates the constraints the metadata of an element declares in the groups being validated.
     */
    <R, E> void validateConstraints(DefaultConstraintValidatorContext<R> context,
                                    @Nullable Object leftBean,
                                    Argument<E> elementArgument,
                                    @Nullable E elementValue) {
        validateConstraints(context, leftBean, elementArgument, elementValue, getConstraints(context, elementArgument.getAnnotationMetadata()));
    }

    <R, E> void validateConstraints(DefaultConstraintValidatorContext<R> context,
                                    @Nullable Object leftBean,
                                    Argument<E> elementArgument,
                                    @Nullable E elementValue,
                                    List<DefaultConstraintDescriptor<Annotation>> constraints) {
        if (constraints.isEmpty()) {
            // no validator runs, so the lifecycle lock is not taken
            return;
        }
        validatorInstances.beginValidation();
        try {
            validateConstraintInstances(context, leftBean, elementArgument, elementValue, constraints);
        } finally {
            validatorInstances.endValidation();
        }
    }

    @SuppressWarnings("unchecked")
    private <R, E> void validateConstraintInstances(DefaultConstraintValidatorContext<R> context,
                                                    @Nullable Object leftBean,
                                                    Argument<E> elementArgument,
                                                    @Nullable E elementValue,
                                                    List<DefaultConstraintDescriptor<Annotation>> constraints) {
        ConstraintTarget constraintTarget = context.getCurrentPath().getConstraintTarget();
        ValidationPath.DefaultMethodNode executableNode = executableNode(context.getCurrentPath());
        for (DefaultConstraintDescriptor<Annotation> constraint : constraints) {
            context.beginConstraint(constraint, leftBean, elementValue);
            // ended on every path, a skipped constraint and a failed one included
            try {
                ConstraintTarget validationAppliesTo = constraint.getValidationAppliesTo();
                if (constraint.hasDefinedConstraintValidatorClasses() || validationAppliesTo != null) {
                    boolean onExecutable = executableNode != null
                        && (constraintTarget == ConstraintTarget.PARAMETERS || constraintTarget == ConstraintTarget.RETURN_VALUE);
                    boolean hasParameters = executableNode != null && executableNode.getMethodReference().getArguments().length > 0;
                    boolean hasReturnValue = executableNode instanceof ValidationPath.DefaultConstructorNode
                        || (executableNode != null && executableNode.getMethodReference().getReturnType().getType() != void.class);
                    // the declaration depends on the constraint and these three alone: a passed check is not repeated
                    int declaration = (onExecutable ? 1 : 0) | (hasParameters ? 2 : 0) | (hasReturnValue ? 4 : 0);
                    if (!constraint.isTargetDeclarationChecked(declaration)) {
                        ConstraintValidatorTargetResolver.checkTargetDeclaration(reflectionSupport,
                            constraint.getType(),
                            constraint.getConstraintValidatorClasses(),
                            validationAppliesTo,
                            onExecutable,
                            hasParameters,
                            hasReturnValue
                        );
                        constraint.targetDeclarationChecked(declaration);
                    }
                }
                if (validationAppliesTo != null && validationAppliesTo != ConstraintTarget.IMPLICIT && validationAppliesTo != constraintTarget) {
                    continue;
                }
                if (implicitlyAppliesElsewhere(constraint, validationAppliesTo, executableNode, constraintTarget)) {
                    continue;
                }
                Class<Annotation> constraintType = constraint.getType();
                List<Class<? extends jakarta.validation.ConstraintValidator<Annotation, ?>>> validatorClasses = constraint.getConstraintValidatorClasses();
                ConstraintValidator<Annotation, E> validator =
                    (ConstraintValidator<Annotation, E>) constraint.resolvedValidator(validatorInstances, elementArgument.getType(), constraintTarget);
                // resolved once for the type and the target, a built-in validator of the registry included
                if (validator == null && constraint.hasDefinedConstraintValidatorClasses()) {
                    if ((constraintTarget == ConstraintTarget.PARAMETERS || constraintTarget == ConstraintTarget.RETURN_VALUE)
                        && !ConstraintValidatorTargetResolver.supportsTarget(reflectionSupport, validatorClasses, constraintTarget)) {
                        // a constraint declared on an executable whose validators do not validate this phase
                        continue;
                    }
                    Class<?> validatedBy = ConstraintValidatorTargetResolver.resolve(reflectionSupport, constraintType, validatorClasses, elementArgument.getType(), constraintTarget);
                    if (validatedBy != null) {
                        Class<jakarta.validation.ConstraintValidator<Annotation, E>> validatedByConstraint = (Class<jakarta.validation.ConstraintValidator<Annotation, E>>) validatedBy;
                        jakarta.validation.ConstraintValidator<Annotation, E> constraintValidator = validatorInstances.get(validatedByConstraint, elementArgument.getType(), constraintTarget, constraint);
                        if (constraintValidator != null) {
                            validator = constraintValidator instanceof ConstraintValidator<Annotation, E> cv
                                ? cv
                                : new JakartaConstraintValidatorAdapter<>(constraintValidator);
                        }
                    }
                    if (validator == null && constraint.includesBuiltInValidators()) {
                        // no configured validator handles the type: the built-in ones kept next to them may
                        validator = constraintValidatorRegistry.findConstraintValidator(constraintType, elementArgument.getType()).orElse(null);
                    }
                    if (validator == null) {
                        if (!validatorClasses.isEmpty()) {
                            throw new UnexpectedTypeException("Cannot find a constraint validator for constraint: " + constraintType.getName() + " and type: " + elementArgument.getType());
                        }
                        continue;
                    }
                    // resolved once for the type and the target: the resolution, the instance lookup and the adapter
                    constraint.resolvedValidator(validatorInstances, elementArgument.getType(), constraintTarget, validator);
                } else if (validator == null) {
                    if (constraintTarget == ConstraintTarget.PARAMETERS) {
                        // a constraint composed of cross-parameter ones is a cross-parameter constraint, and needs
                        // a cross-parameter validator of its own, as the reference implementation requires
                        if (composesCrossParameterConstraints(constraint)) {
                            throw new ConstraintDefinitionException("Cross-parameter constraint " + constraintType.getName()
                                + " has no cross-parameter validator");
                        }
                        continue;
                    }
                    validator = constraintValidatorRegistry.findConstraintValidator(constraintType, elementArgument.getType()).orElse(null);
                    // a built-in validator is the registry's for good; a validator bean may be of another scope
                    if (validator != null && ValidationMetadataSupport.standardConstraint(constraintType.getName()) == constraintType) {
                        constraint.resolvedValidator(validatorInstances, elementArgument.getType(), constraintTarget, validator);
                    }
                }
                if (validator == null || validator == ConstraintValidator.VALID) {
                    if (validateComposingConstraints(context, leftBean, elementArgument, elementValue, constraint)) {
                        continue;
                    }
                    throw new UnexpectedTypeException("Cannot find a constraint validator for constraint: " + constraintType.getName() + " and type: " + elementArgument.getType());
                }
                boolean failed;
                try {
                    int reportedBefore = context.reportedViolations();
                    failed = !validator.isValid(elementValue, constraint.getAnnotationValue(), context);
                    if (failed) {
                        if (!context.isDefaultConstraintViolationDisabled()) {
                            context.addViolation(createConstraintViolation(context, leftBean, elementValue, constraint));
                        } else if (context.reportedViolations() == reportedBefore) {
                            // this validator reported nothing, whatever the constraints before it did
                            throw new ValidationException("Default violation is disabled and no violations were added");
                        }
                    }
                } catch (ValidationException e) {
                    throw e;
                } catch (Exception e) {
                    throw new ValidationException("Cannot call 'isValid' on: " + validator.getClass().getName(), e);
                }

                // the evaluation of the constraints composing one reported as a single violation stops on the first
                // failure, as ReportAsSingleViolation requires: the failure of the composed validator is the first
                if (!failed || !constraint.isReportAsSingleViolation()) {
                    validateComposingConstraints(context, leftBean, elementArgument, elementValue, constraint);
                }
            } finally {
                context.endConstraint();
            }
        }
    }

    private boolean composesCrossParameterConstraints(DefaultConstraintDescriptor<Annotation> constraint) {
        if (!constraint.hasComposingConstraints()) {
            return false;
        }
        for (DefaultConstraintDescriptor<Annotation> composing : constraint.composingConstraintList()) {
            ConstraintTarget appliesTo = composing.getValidationAppliesTo();
            if (appliesTo == ConstraintTarget.PARAMETERS
                || (composing.hasDefinedConstraintValidatorClasses()
                    && !ConstraintValidatorTargetResolver.supportsTarget(reflectionSupport, composing.getConstraintValidatorClasses(), ConstraintTarget.RETURN_VALUE))
                || composesCrossParameterConstraints(composing)) {
                return true;
            }
        }
        return false;
    }

    private <R, E> boolean validateComposingConstraints(DefaultConstraintValidatorContext<R> context,
                                                        @Nullable Object leftBean,
                                                        Argument<E> elementArgument,
                                                        @Nullable E elementValue,
                                                        DefaultConstraintDescriptor<Annotation> constraint) {
        if (!constraint.hasComposingConstraints()) {
            return false;
        }
        List<DefaultConstraintDescriptor<Annotation>> composingConstraints = constraint.composingConstraintList();
        if (constraint.isReportAsSingleViolation()) {
            // violations keep their report order: the composing ones, past the size before, give way to the composed one
            // a composing violation equal to one reported before adds nothing to the set: the reports are counted
            Set<ConstraintViolation<R>> violations = context.getOverallViolations();
            int before = violations.size();
            int reportedBefore = context.reportedViolations();
            // evaluated one by one, up to the first that fails, as ReportAsSingleViolation requires
            for (DefaultConstraintDescriptor<Annotation> composingConstraint : composingConstraints) {
                validateConstraints(context, leftBean, elementArgument, elementValue, List.of(composingConstraint));
                if (context.reportedViolations() > reportedBefore) {
                    break;
                }
            }
            if (context.reportedViolations() > reportedBefore) {
                Iterator<ConstraintViolation<R>> iterator = violations.iterator();
                for (int i = 0; iterator.hasNext(); i++) {
                    iterator.next();
                    if (i >= before) {
                        iterator.remove();
                    }
                }
                context.addViolation(createConstraintViolation(context, leftBean, elementValue, constraint));
            }
        } else {
            validateConstraints(context, leftBean, elementArgument, elementValue, composingConstraints);
        }
        return true;
    }

    <R> DefaultConstraintViolation<R> createConstraintViolation(DefaultConstraintValidatorContext<R> context,
                                                                @Nullable Object leftBean,
                                                                @Nullable Object elementValue,
                                                                ConstraintDescriptor<Annotation> constraint) {
        final String contextTemplate = context.getMessageTemplate();
        final String messageTemplate = contextTemplate != null ? contextTemplate : constraint.getMessageTemplate();
        final String message;
        try {
            // a template the validator set may carry what it validated, as one it builds a violation with does
            message = messageInterpolator.interpolate(messageTemplate,
                new DefaultMessageInterpolatorContext(context, constraint, elementValue, contextTemplate != null));
        } catch (ValidationException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new ValidationException("Exception during message interpolation", e);
        }

        return new DefaultConstraintViolation<>(
            context.getRootBean(),
            context.getRootClass(),
            leftBean,
            elementValue,
            message,
            messageTemplate,
            new ValidationPath(context.getCurrentPath()),
            constraint,
            context.getExecutableParameterValues(),
            context.getExecutableReturnValue()
        );
    }

    /**
     * The constraints the metadata declares in the groups being validated.
     */
    <R> List<DefaultConstraintDescriptor<Annotation>> getConstraints(DefaultConstraintValidatorContext<R> context,
                                                                     AnnotationMetadata annotationMetadata) {
        List<DefaultConstraintDescriptor<Annotation>> cached = describe(annotationMetadata);
        // the list is shared: copied only when the groups validated leave a constraint out
        for (int i = 0; i < cached.size(); i++) {
            if (!context.containsGroup(cached.get(i).getGroups())) {
                List<DefaultConstraintDescriptor<Annotation>> included = new ArrayList<>(cached.size());
                for (DefaultConstraintDescriptor<Annotation> descriptor : cached) {
                    if (context.containsGroup(descriptor.getGroups())) {
                        included.add(descriptor);
                    }
                }
                return included;
            }
        }
        return cached;
    }

    /**
     * The constraints declared by metadata, whatever their groups.
     *
     * @param annotationMetadata The metadata
     * @return The constraints, a shared list
     */
    List<DefaultConstraintDescriptor<Annotation>> describe(AnnotationMetadata annotationMetadata) {
        List<DefaultConstraintDescriptor<Annotation>> cached = constraintCache.get(annotationMetadata);
        if (cached == null) {
            if (constraintCache.size() > MAX_CACHED_CONSTRAINTS) {
                constraintCache.clear();
            }
            // built outside the map: describing a constraint may look up the constraints of other metadata
            cached = describeConstraints(annotationMetadata);
            List<DefaultConstraintDescriptor<Annotation>> existing = constraintCache.putIfAbsent(annotationMetadata, cached);
            if (existing != null) {
                cached = existing;
            }
        }
        return cached;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private List<DefaultConstraintDescriptor<Annotation>> describeConstraints(AnnotationMetadata annotationMetadata) {
        List<DefaultConstraintDescriptor<Annotation>> descriptors = new ArrayList<>();
        // the types are filtered to the declared constraints already, when the element declares any
        Set<Class<? extends Annotation>> constraintTypes = ConstraintContainers.constraintTypes(reflectionSupport, annotationMetadata, reflectionSupport.classLoader());
        for (Class<? extends Annotation> constraintType : constraintTypes) {
            Map<String, AnnotationValue<? extends Annotation>> uniqueAnnotationValues = new LinkedHashMap<>();
            for (AnnotationValue<? extends Annotation> annotationValue : ConstraintContainers.values(reflectionSupport, annotationMetadata, constraintType)) {
                uniqueAnnotationValues.putIfAbsent(ConstraintAnnotationKey.of(constraintType, annotationValue), annotationValue);
            }
            for (AnnotationValue<? extends Annotation> annotationValue : uniqueAnnotationValues.values()) {
                declarations.checkConstraintDefinition(constraintType, annotationValue);
                descriptors.add(DefaultConstraintDescriptor.of(reflectionSupport,
                    (Class<Annotation>) constraintType,
                    (AnnotationValue<Annotation>) annotationValue,
                    annotationMetadata,
                    validatorOverrides));
            }
        }
        return descriptors;
    }

    /**
     * @return The node of the executable being validated, {@code null} when a bean is
     */
    private static ValidationPath.@Nullable DefaultMethodNode executableNode(ValidationPath path) {
        for (int i = path.size() - 1; i >= 0; i--) {
            if (path.get(i) instanceof ValidationPath.DefaultMethodNode methodNode) {
                return methodNode;
            }
        }
        return null;
    }

    /**
     * A constraint with validators of both the parameters and the annotated element, declared on an executable
     * without a target, applies to the return value of an executable without parameters and to the parameters
     * of one without a return value (section 4.5.2.1): not to the other phase.
     */
    private boolean implicitlyAppliesElsewhere(DefaultConstraintDescriptor<Annotation> constraint,
                                               @Nullable ConstraintTarget validationAppliesTo,
                                               ValidationPath.@Nullable DefaultMethodNode executableNode,
                                               ConstraintTarget constraintTarget) {
        if (executableNode == null
            || (validationAppliesTo != null && validationAppliesTo != ConstraintTarget.IMPLICIT)
            || (constraintTarget != ConstraintTarget.PARAMETERS && constraintTarget != ConstraintTarget.RETURN_VALUE)
            || !constraint.hasDefinedConstraintValidatorClasses()) {
            return false;
        }
        List<? extends Class<?>> validatorClasses = constraint.getConstraintValidatorClasses();
        if (!ConstraintValidatorTargetResolver.supportsTarget(reflectionSupport, validatorClasses, ConstraintTarget.PARAMETERS)
            || !ConstraintValidatorTargetResolver.supportsTarget(reflectionSupport, validatorClasses, ConstraintTarget.RETURN_VALUE)) {
            return false;
        }
        boolean hasParameters = executableNode.getMethodReference().getArguments().length > 0;
        boolean hasReturnValue = executableNode instanceof ValidationPath.DefaultConstructorNode
            || executableNode.getMethodReference().getReturnType().getType() != void.class;
        if (!hasParameters) {
            return constraintTarget != ConstraintTarget.RETURN_VALUE;
        }
        return !hasReturnValue && constraintTarget != ConstraintTarget.PARAMETERS;
    }

    /**
     * A Jakarta constraint validator run as a Micronaut one.
     *
     * @param <E> The validated type
     */
    private static final class JakartaConstraintValidatorAdapter<E> implements ConstraintValidator<Annotation, E> {

        private final jakarta.validation.ConstraintValidator<Annotation, E> delegate;

        JakartaConstraintValidatorAdapter(jakarta.validation.ConstraintValidator<Annotation, E> delegate) {
            this.delegate = delegate;
        }

        @Override
        public void initialize(Annotation constraintAnnotation) {
            delegate.initialize(constraintAnnotation);
        }

        @Override
        public boolean isValid(@Nullable E value, AnnotationValue<Annotation> annotationMetadata, ConstraintValidatorContext context) {
            return delegate.isValid(value, context);
        }
    }

}
