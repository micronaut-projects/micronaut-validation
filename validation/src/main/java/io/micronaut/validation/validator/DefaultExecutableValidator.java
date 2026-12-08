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

import io.micronaut.context.ExecutionHandleLocator;
import io.micronaut.core.annotation.AnnotationMetadata;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.async.publisher.Publishers;
import io.micronaut.core.beans.BeanConstructor;
import io.micronaut.core.beans.BeanIntrospection;
import io.micronaut.core.beans.BeanIntrospector;
import io.micronaut.core.beans.BeanMethod;
import io.micronaut.core.convert.ConversionService;
import io.micronaut.core.type.Argument;
import io.micronaut.core.type.ArgumentValue;
import io.micronaut.core.type.MutableArgumentValue;
import io.micronaut.core.type.ReturnType;
import io.micronaut.core.util.ArrayUtils;
import io.micronaut.inject.ExecutableMethod;
import io.micronaut.inject.MethodReference;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ParameterNameProvider;
import jakarta.validation.Valid;
import jakarta.validation.ValidationException;
import org.jspecify.annotations.Nullable;
import org.reactivestreams.Publisher;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletionStage;

import static io.micronaut.validation.validator.ValidationChecks.requireNonNull;

/**
 * The validation of the parameters and return values of methods and constructors, the reactive ones included.
 *
 * @since 5.3.0
 */
@Internal
final class DefaultExecutableValidator {

    private final DefaultValidator validator;
    private final ReflectionSupport reflectionSupport;
    private final BeanIntrospector beanIntrospector;
    private final ExecutionHandleLocator executionHandleLocator;
    private final ConversionService conversionService;
    private final ValidatorDeclarations declarations;
    private final ValidationTraversal traversal;
    private final ConstraintEvaluator constraints;

    DefaultExecutableValidator(DefaultValidator validator,
                               ReflectionSupport reflectionSupport,
                               ExecutionHandleLocator executionHandleLocator,
                               ConversionService conversionService,
                               ValidatorDeclarations declarations,
                               ValidationTraversal traversal,
                               ConstraintEvaluator constraints) {
        this.validator = validator;
        this.reflectionSupport = reflectionSupport;
        this.beanIntrospector = reflectionSupport.introspector();
        this.executionHandleLocator = executionHandleLocator;
        this.conversionService = conversionService;
        this.declarations = declarations;
        this.traversal = traversal;
        this.constraints = constraints;
    }

    <T> Set<ConstraintViolation<T>> validateParameters(T object, ExecutableMethod method, Object[] parameterValues, @Nullable BeanValidationContext validationContext) {
        requireNonNull("parameterValues", parameterValues);
        requireNonNull("object", object);
        requireNonNull("method", method);
        final BeanValidationContext beanValidationContext = requireNonNull("context", validationContext);
        final ValidatorDeclarations.ExecutablePlan plan = parametersPlan(method);
        final Argument<?>[] arguments = plan.configured().arguments();
        if (arguments.length != parameterValues.length) {
            throw new IllegalArgumentException("The method parameter array must have exactly " + arguments.length + " elements.");
        }
        return validateMethodParameters(object, method, plan, parameterValues, beanValidationContext);
    }

    @SuppressWarnings("unchecked")
    <T> Set<ConstraintViolation<T>> validateParameters(T object, ExecutableMethod method, Collection<MutableArgumentValue<?>> argumentValues, Class<?>... groups) {
        requireNonNull("object", object);
        requireNonNull("method", method);
        requireNonNull("parameterValues", argumentValues);
        requireNonNull("groups", groups);

        final ValidatorDeclarations.ExecutablePlan plan = parametersPlan(method);
        final Argument<?>[] arguments = plan.configured().arguments();
        if (arguments.length != argumentValues.size()) {
            throw new IllegalArgumentException("The method parameter array must have exactly " + arguments.length + " elements.");
        }

        Object[] parameters = argumentValues.stream().map(ArgumentValue::getValue).toArray();
        Set<ConstraintViolation<T>> violations = validateMethodParameters(object, method, plan, parameters, BeanValidationContext.fromGroups(groups));
        // a publisher or a completion stage is validated as it delivers: the argument becomes the instrumented one
        int index = 0;
        for (MutableArgumentValue<?> argumentValue : argumentValues) {
            Object parameter = parameters[index++];
            if (parameter != argumentValue.getValue()) {
                ((MutableArgumentValue<Object>) argumentValue).setValue(parameter);
            }
        }
        return violations;
    }

    private ValidatorDeclarations.ExecutablePlan parametersPlan(ExecutableMethod<?, ?> method) {
        final ValidatorDeclarations.ExecutablePlan plan = declarations.executablePlan(method);
        declarations.checkParameterDeclarations(plan, constraints::describe);
        return plan;
    }

    private <T> Set<ConstraintViolation<T>> validateMethodParameters(T object,
                                                                    ExecutableMethod<?, ?> method,
                                                                    ValidatorDeclarations.ExecutablePlan plan,
                                                                    Object[] parameters,
                                                                    BeanValidationContext validationContext) {
        DefaultConstraintValidatorContext<T> context = new DefaultConstraintValidatorContext<>(validator, null, object, validationContext);
        try (DefaultConstraintValidatorContext.ValidationCloseable ignored1 = context.withExecutableParameterValues(parameters);
             ValidationPath.ContextualPath ignored = context.getCurrentPath().addMethodNode(method);
             DefaultConstraintValidatorContext.ValidationCloseable ignored2 = context.withImplicitGroup(plan.parameterImplicitGroup())) {
            validateParametersInternal(context, object, plan.crossParameterArgument(), parameters, plan.configured().arguments(), getParameterNames(method, plan));
        }
        return Collections.unmodifiableSet(context.getOverallViolations());
    }

    /**
     * The method as the runtime type of the object declares it: a method of a super type names every
     * declaration overriding it, so the constraints the implementation adds apply as well, see
     * Jakarta Validation 5.6.5. Without a description of the runtime type, the method is described alone.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    <T> ExecutableMethod<T, Object> executableMethod(@Nullable Object object, Method method) {
        Class<?> declaringType = method.getDeclaringClass();
        if (object != null && object.getClass() != declaringType && declaringType.isInstance(object) && overridable(method)) {
            Class<Object> receiverType = (Class<Object>) object.getClass();
            Class<?>[] parameterTypes = method.getParameterTypes();
            BeanIntrospection<Object> introspection = validator.getBeanIntrospection(receiverType);
            if (introspection != null) {
                for (BeanMethod<Object, Object> beanMethod : introspection.getBeanMethods()) {
                    if (beanMethod.getName().equals(method.getName())
                        && Arrays.equals(Argument.toClassArray(beanMethod.getArguments()), parameterTypes)
                        && overrides(beanMethod.getDeclaringType(), method)) {
                        // described from the receiver: its hierarchy holds every type declaring the method, an
                        // interface the receiver adds to a class it inherits the method from included
                        return (ExecutableMethod) new IntrospectedExecutable<>(receiverType, beanMethod, method);
                    }
                }
            }
            // without an introspection of the receiver: the method the receiver runs, described from the receiver
            ExecutableMethod<Object, Object> implementation = reflectionSupport.isReflectionEnabled() ? implementation(receiverType, method) : null;
            if (implementation != null) {
                return (ExecutableMethod) implementation;
            }
        }
        return reflectionSupport.executableMethod(executionHandleLocator, beanIntrospector, method);
    }

    /**
     * The method a receiver runs for the one named, described from the receiver when the receiver's nearest
     * declaration is that method or no class declares one, as for a default method an interface of the receiver
     * supplies; else from the class declaring the method that runs, a declaration of the receiver of the same
     * signature then being a method of its own. A declaration overrides the method named through the declarations
     * between them, one widening a package-private method included, and only a public method of a class implements
     * a method of an interface, see JLS 8.4.8.1. Null when no class overrides the method named, the method then
     * being described alone.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private @Nullable ExecutableMethod<Object, Object> implementation(Class<?> receiverType, Method method) {
        Class<?> declaringType = method.getDeclaringClass();
        // the declarations of the classes from the receiver up to the type declaring the method, the nearest first
        List<Method> declarations = new ArrayList<>();
        for (Class<?> type = receiverType; type != null && type != Object.class && type != declaringType; type = reflectionSupport.superType(type)) {
            Method declared = reflectionSupport.declaredMethod(type, method.getName(), method.getParameterTypes());
            if (declared != null) {
                declarations.add(declared);
            }
        }
        Method overriding = method;
        for (int i = declarations.size() - 1; i >= 0; i--) {
            Method declared = declarations.get(i);
            if (overridable(declared)
                && (!overriding.getDeclaringClass().isInterface() || Modifier.isPublic(declared.getModifiers()))
                && overrides(declared.getDeclaringClass(), overriding)) {
                overriding = declared;
            }
        }
        if (!declarations.isEmpty() && overriding == method && !declaringType.isInterface()) {
            // no class of the receiver overrides a class method: the method named runs, described alone
            return null;
        }
        // an interface method no class implements runs as a default method an interface of the receiver supplies,
        // a private or static class method of the same signature aside
        Class<?> describedType = overriding == method || overriding == declarations.get(0) ? receiverType : overriding.getDeclaringClass();
        ExecutableMethod<Object, Object> executable = reflectionSupport.executableMethod(executionHandleLocator, beanIntrospector, overriding);
        return new CallerSuppliedExecutable<>((Class) describedType, executable, method);
    }

    private static boolean overridable(Method method) {
        int modifiers = method.getModifiers();
        return !Modifier.isPrivate(modifiers) && !Modifier.isStatic(modifiers);
    }

    /**
     * Whether a method of the given type with the signature of the method overrides it: the type is a proper
     * subtype of the one declaring the method, and a package-private method is overridden from its package only.
     */
    private static boolean overrides(Class<?> type, Method method) {
        Class<?> declaringType = method.getDeclaringClass();
        if (type == declaringType) {
            return false;
        }
        if (declaringType.isInterface()) {
            // the receiver implements the interface: the public method it has of the signature implements the
            // interface method, inherited from a class not implementing the interface included
            return Modifier.isPublic(method.getModifiers());
        }
        if (!declaringType.isAssignableFrom(type)) {
            return false;
        }
        int modifiers = method.getModifiers();
        if (!Modifier.isPublic(modifiers) && !Modifier.isProtected(modifiers)) {
            return type.getPackageName().equals(declaringType.getPackageName());
        }
        return true;
    }

    @SuppressWarnings("unchecked")
    <T> Set<ConstraintViolation<T>> validateReturnValue(T bean, ExecutableMethod<?, Object> executableMethod, @Nullable Object returnValue, @Nullable BeanValidationContext validationContext) {
        requireNonNull("object", bean);
        requireNonNull("method", executableMethod);
        final ValidatorDeclarations.ExecutablePlan plan = declarations.executablePlan(executableMethod);
        declarations.checkReturnValueDeclarations(plan);
        final Argument<Object> returnArgument = (Argument<Object>) plan.configured().returnArgument();
        final DefaultConstraintValidatorContext<T> context = new DefaultConstraintValidatorContext<>(validator, null, bean, requireNonNull("validationContext", validationContext));

        try (DefaultConstraintValidatorContext.ValidationCloseable ignored1 = context.withExecutableReturnValue(returnValue);
             ValidationPath.ContextualPath ignored2 = context.getCurrentPath().addMethodNode(executableMethod);
             ValidationPath.ContextualPath ignored3 = context.getCurrentPath().addReturnValueNode()) {
            context.validateInGroups(context.findGroupSequences(bean), canCascade -> {
                // the conversions of the return value apply to the beans cascaded through its type arguments too,
                // as the ones of a parameter do; applied within the step, they leave the groups of the return
                // value's own constraints as requested
                try (DefaultConstraintValidatorContext.ValidationCloseable ignored4 = context.convertGroups(returnArgument.getAnnotationMetadata())) {
                    traversal.visitElement(context, bean, returnArgument, returnArgument.getAnnotationMetadata(), returnValue, canCascade, ValidationTraversal.Cascade.UNCHECKED);
                }
            });
        }
        return Collections.unmodifiableSet(context.getOverallViolations());
    }

    /**
     * The parameter values a caller passes with a {@link java.lang.reflect.Method} or a {@link Constructor}, as
     * {@code ExecutableValidator} requires: an array of one value per parameter. The values are not checked against
     * the parameter types, which the specification leaves to the caller: the TCK passes an {@code Integer} for a
     * {@code long}.
     *
     * @param parameterTypes The types of the parameters of the executable
     * @param parameterValues The values
     * @throws IllegalArgumentException if the values are null or of another number
     */
    static void checkParameterValues(Class<?>[] parameterTypes, Object @Nullable [] parameterValues) {
        if (parameterValues == null) {
            throw new IllegalArgumentException("The parameter values must not be null");
        }
        if (parameterValues.length != parameterTypes.length) {
            throw new IllegalArgumentException("Expected exactly [" + parameterTypes.length + "] parameter values, got [" + parameterValues.length + "]");
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    <T> Set<ConstraintViolation<T>> validateConstructorParameters(Constructor<? extends T> constructor, Object[] parameterValues, Class<?>... groups) {
        requireNonNull("constructor", constructor);
        requireNonNull("groups", groups);
        checkParameterValues(constructor.getParameterTypes(), parameterValues);

        final Class<? extends T> declaringClass = constructor.getDeclaringClass();
        final BeanIntrospection<? extends T> introspection = validator.getBeanIntrospection(declaringClass);
        final BeanConstructor<? extends T> beanConstructor = reflectionSupport.beanConstructor((BeanIntrospection) introspection, (Constructor) constructor);
        return validateConstructorParameters(
            declaringClass,
            introspection,
            beanConstructor.getAnnotationMetadata(),
            beanConstructor.getArguments(),
            parameterValues,
            BeanValidationContext.fromGroups(groups),
            getParameterNames(constructor)
        );
    }

    <T> Set<ConstraintViolation<T>> validateConstructorParameters(BeanIntrospection<? extends T> introspection, Object[] parameterValues, Class<?>... groups) {
        requireNonNull("introspection", introspection);
        requireNonNull("groups", groups);

        // the constructor itself carries its cross-parameter constraints
        final BeanConstructor<? extends T> constructor = introspection.getConstructor();
        return validateConstructorParameters(
            introspection.getBeanType(),
            introspection,
            constructor.getAnnotationMetadata(),
            constructor.getArguments(),
            parameterValues,
            BeanValidationContext.fromGroups(groups),
            null
        );
    }

    /**
     * Validates the parameters of a constructor: the constraints of each parameter, its cascade, and the
     * cross-parameter constraints of the constructor. The root bean is {@code null}, the constructor having not
     * run; the root bean class is the declaring type.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    <T> Set<ConstraintViolation<T>> validateConstructorParameters(Class<? extends T> beanType,
                                                                  @Nullable BeanIntrospection<? extends T> introspection,
                                                                  AnnotationMetadata constructorMetadata,
                                                                  Argument<?>[] constructorArguments,
                                                                  Object @Nullable [] parameterValues,
                                                                  BeanValidationContext validationContext,
                                                                  @Nullable List<String> parameterNames) {
        parameterValues = parameterValues != null ? parameterValues : ArrayUtils.EMPTY_OBJECT_ARRAY;
        final int argLength = constructorArguments.length;
        if (parameterValues.length != argLength) {
            throw new IllegalArgumentException("Expected exactly [" + argLength + "] constructor arguments");
        }
        DefaultConstraintValidatorContext<T> context = introspection == null
            ? (DefaultConstraintValidatorContext<T>) DefaultConstraintValidatorContext.forConstructor(validator, (Class<T>) beanType, validationContext)
            : (DefaultConstraintValidatorContext<T>) new DefaultConstraintValidatorContext(validator, introspection, null, validationContext);
        ValidatorDeclarations.ConfiguredExecutable configured = declarations.configuredConstructor(beanType, constructorMetadata, constructorArguments);
        try (DefaultConstraintValidatorContext.ValidationCloseable ignored1 = context.withExecutableParameterValues(parameterValues);
             ValidationPath.ContextualPath ignored = context.getCurrentPath().addConstructorNode(ValidationPath.simpleName(beanType), beanType, constructorArguments)) {
            validateParametersInternal(context, null, configured.crossParameterArgument(), parameterValues, configured.arguments(), parameterNames);
        }
        return Collections.unmodifiableSet(context.getOverallViolations());
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    <T> Set<ConstraintViolation<T>> validateConstructorReturnValue(Constructor<? extends T> constructor, T createdObject, Class<?>... groups) {
        requireNonNull("constructor", constructor);
        requireNonNull("createdObject", createdObject);
        requireNonNull("groups", groups);
        final Class<? extends T> declaringClass = constructor.getDeclaringClass();
        final BeanIntrospection<? extends T> introspection = validator.getBeanIntrospection(declaringClass);
        final BeanConstructor<? extends T> beanConstructor = reflectionSupport.beanConstructor((BeanIntrospection) introspection, (Constructor) constructor);
        // the constraints of a constructor apply to the object it creates: the root bean is null, like for its parameters
        final DefaultConstraintValidatorContext<T> context = introspection == null
            ? (DefaultConstraintValidatorContext<T>) DefaultConstraintValidatorContext.forConstructor(validator, (Class<T>) declaringClass, BeanValidationContext.fromGroups(groups))
            : (DefaultConstraintValidatorContext<T>) new DefaultConstraintValidatorContext(validator, introspection, null, BeanValidationContext.fromGroups(groups));
        final ValidatorDeclarations.ConfiguredExecutable configured = declarations.configuredConstructor(declaringClass, beanConstructor.getAnnotationMetadata(), beanConstructor.getArguments());
        final AnnotationMetadata constructorMetadata = configured.annotationMetadata();
        ExecutableHierarchy.checkGroupConversions(reflectionSupport, constructorMetadata, constructorMetadata.hasStereotype(Valid.class));
        final Argument<T> returnArgument = (Argument<T>) configured.returnArgument();
        try (DefaultConstraintValidatorContext.ValidationCloseable ignored1 = context.withExecutableReturnValue(createdObject);
             ValidationPath.ContextualPath ignored2 = context.getCurrentPath().addConstructorNode(ValidationPath.simpleName(declaringClass), declaringClass, beanConstructor.getArguments());
             ValidationPath.ContextualPath ignored3 = context.getCurrentPath().addReturnValueNode()) {
            context.validateInGroups(context.findGroupSequences(createdObject), canCascade ->
                traversal.visitElement(context, createdObject, returnArgument, constructorMetadata, createdObject, canCascade, ValidationTraversal.Cascade.UNCHECKED));
        }
        return Collections.unmodifiableSet(context.getOverallViolations());
    }

    <T> Publisher<Object> validateReturnedPublisher(T bean, ExecutableMethod<?, Object> executableMethod, Publisher<Object> publisher, Class<?>... groups) {
        requireNonNull("publisher", publisher);
        final Argument<?> returnArgument = declarations.executablePlan(executableMethod).configured().returnArgument();
        return ReactiveValidation.validateReturnedPublisher(validator, conversionService, bean, executableMethod, returnArgument, publisher, groups);
    }

    <T> CompletionStage<Object> validateReturnedCompletionStage(T bean, ExecutableMethod<?, Object> executableMethod, CompletionStage<Object> completionStage, Class<?>... groups) {
        requireNonNull("completionStage", completionStage);
        final Argument<?> returnArgument = declarations.executablePlan(executableMethod).configured().returnArgument();
        return ReactiveValidation.validateReturnedCompletionStage(validator, bean, executableMethod, returnArgument, completionStage, groups);
    }

    @SuppressWarnings("unchecked")
    <T> Set<ConstraintViolation<T>> validateReturnedContainer(T bean, ExecutableMethod<?, Object> executableMethod, @Nullable Object container, Class<?>... groups) {
        final Argument<Object> returnArgument = (Argument<Object>) declarations.executablePlan(executableMethod).configured().returnArgument();
        DefaultConstraintValidatorContext<T> context = new DefaultConstraintValidatorContext<>(validator, null, bean, BeanValidationContext.fromGroups(groups));
        try (DefaultConstraintValidatorContext.ValidationCloseable ignored1 = context.withExecutableReturnValue(container);
             ValidationPath.ContextualPath ignored2 = context.getCurrentPath().addMethodNode(executableMethod);
             ValidationPath.ContextualPath ignored3 = context.getCurrentPath().addReturnValueNode()) {
            context.validateInGroups(context.findGroupSequences(bean), canCascade ->
                constraints.validateConstraints(context, bean, returnArgument, container));
        }
        return Collections.unmodifiableSet(context.getOverallViolations());
    }

    <T> Publisher<T> validatePublisher(ReturnType<?> returnType, Publisher<T> publisher, Class<?>... groups) {
        requireNonNull("publisher", publisher);
        requireNonNull("returnType", returnType);
        requireNonNull("groups", groups);
        return ReactiveValidation.validatePublisher(validator, conversionService, returnType, publisher, groups);
    }

    <T> CompletionStage<T> validateCompletionStage(CompletionStage<T> completionStage, Argument<T> argument, Class<?>... groups) {
        requireNonNull("completionStage", completionStage);
        requireNonNull("groups", groups);

        // the groups are active only while the value is validated, so the whole sequence runs once it completes
        return completionStage.thenApply(value -> {
            DefaultConstraintValidatorContext<Object> context = new DefaultConstraintValidatorContext<>(validator, null, null, BeanValidationContext.fromGroups(groups));
            context.validateInGroups(context.findGroupSequences(), canCascade ->
                ReactiveValidation.validateCompletedValue(validator, context, argument, value, true));
            if (!context.getOverallViolations().isEmpty()) {
                throw validator.constraintViolationException(context.getOverallViolations());
            }
            return value;
        });
    }

    @SuppressWarnings("unchecked")
    private <T> void validateParametersInternal(DefaultConstraintValidatorContext<T> context,
                                                @Nullable T bean,
                                                @Nullable Argument<Object[]> crossParameterArgument,
                                                Object[] parameters,
                                                Argument<?>[] arguments,
                                                @Nullable List<String> parameterNames) {
        context.validateInGroups(context.findGroupSequences(bean), canCascade -> {
            if (crossParameterArgument != null) {
                try (ValidationPath.ContextualPath ignored = context.getCurrentPath().addCrossParameterNode()) {
                    constraints.validateConstraints(context, bean, crossParameterArgument, parameters);
                }
            }

            for (int parameterIndex = 0; parameterIndex < arguments.length; parameterIndex++) {
                Argument<Object> argument = (Argument<Object>) arguments[parameterIndex];
                if (!ArgumentValidationMetadata.isValidated(reflectionSupport, argument) && !ArgumentValidationMetadata.hasValidatedTypeArgument(reflectionSupport, argument)) {
                    continue;
                }
                try (ValidationPath.ContextualPath ignored = context.getCurrentPath().addParameterNode(parameterName(argument, parameterNames, parameterIndex), parameterIndex);
                     DefaultConstraintValidatorContext.ValidationCloseable ignore = context.convertGroups(argument.getAnnotationMetadata())) {
                    final Class<Object> parameterType = argument.getType();
                    final Object parameterValue = parameters[parameterIndex];
                    final boolean hasValue = parameterValue != null;
                    final boolean isPublisher = hasValue && Publishers.isConvertibleToPublisher(parameterType);
                    final boolean isCompletionStage = hasValue && CompletionStage.class.isAssignableFrom(parameterType);
                    if (isPublisher || isCompletionStage) {
                        // the constraints of the container itself apply now, the values it holds as they arrive
                        constraints.validateConstraints(context, bean, argument, parameterValue);
                    }
                    if (isPublisher) {
                        ReactiveValidation.instrumentPublisherArgumentWithValidation(validator, context, parameters, parameterIndex, argument, parameterValue, canCascade);
                    } else if (isCompletionStage) {
                        ReactiveValidation.instrumentCompletionStageArgumentWithValidation(validator, context, parameters, parameterIndex, argument, parameterValue, canCascade);
                    } else {
                        traversal.visitElement(context, bean, argument, argument.getAnnotationMetadata(), parameterValue, canCascade, ValidationTraversal.Cascade.UNCHECKED);
                    }
                }
            }
        });
    }

    private @Nullable List<String> getParameterNames(MethodReference<?, ?> method) {
        if (declarations.parameterNameProvider() == null) {
            return null;
        }
        return method instanceof ExecutableMethod<?, ?> executableMethod
            ? getParameterNames(method, declarations.executablePlan(executableMethod))
            : getParameterNames(method, null);
    }

    private @Nullable List<String> getParameterNames(MethodReference<?, ?> method, ValidatorDeclarations.@Nullable ExecutablePlan plan) {
        ParameterNameProvider parameterNameProvider = declarations.parameterNameProvider();
        if (parameterNameProvider == null) {
            return null;
        }
        // the Java method is resolved once per method: no Java method without the reflection module, the names
        // compiled into the metadata then stand
        Method targetMethod = plan == null ? targetMethod(method) : plan.targetMethod(() -> targetMethod(method));
        return targetMethod == null ? null : parameterNameProvider.getParameterNames(targetMethod);
    }

    private @Nullable Method targetMethod(MethodReference<?, ?> method) {
        try {
            return reflectionSupport.targetMethod(method);
        } catch (ValidationException e) {
            return null;
        }
    }

    private @Nullable List<String> getParameterNames(Constructor<?> constructor) {
        ParameterNameProvider parameterNameProvider = declarations.parameterNameProvider();
        if (parameterNameProvider == null) {
            return null;
        }
        return parameterNameProvider.getParameterNames(constructor);
    }

    String parameterName(MethodReference<?, ?> method, int index) {
        return parameterName(method.getArguments()[index], getParameterNames(method), index);
    }

    /**
     * @param constructor The reference of a constructor node, which has no target method
     * @param index The index of a parameter
     * @return The name of the parameter, as the parameter name provider gives it where one is configured
     */
    String constructorParameterName(MethodReference<?, ?> constructor, int index) {
        Argument<?>[] arguments = constructor.getArguments();
        return parameterName(arguments[index], declarations.parameterNames(constructor.getDeclaringType(), arguments), index);
    }

    private static String parameterName(Argument<?> argument, @Nullable List<String> parameterNames, int index) {
        if (parameterNames != null && parameterNames.size() > index) {
            return parameterNames.get(index);
        }
        return argument.getName();
    }
}
