/*
 * Copyright 2017-2024 original authors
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

import io.micronaut.core.annotation.AnnotationMetadata;
import io.micronaut.core.annotation.AnnotationMetadataDelegate;
import io.micronaut.core.annotation.AnnotationValue;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Introspected;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import io.micronaut.core.annotation.Vetoed;
import io.micronaut.inject.annotation.AnnotationMetadataHierarchy;
import io.micronaut.inject.ast.ClassElement;
import io.micronaut.inject.ast.ConstructorElement;
import io.micronaut.inject.ast.Element;
import io.micronaut.inject.ast.FieldElement;
import io.micronaut.inject.ast.MethodElement;
import io.micronaut.inject.ast.ParameterElement;
import io.micronaut.inject.ast.TypedElement;
import io.micronaut.inject.ast.annotation.MutableAnnotationMetadataDelegate;
import io.micronaut.inject.processing.ProcessingException;
import io.micronaut.inject.validation.RequiresValidation;
import io.micronaut.inject.visitor.TypeElementVisitor;
import io.micronaut.inject.visitor.VisitorContext;

import java.lang.annotation.Annotation;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * The visitor creates annotations utilized by the Validator.
 * It adds @RequiresValidation annotation to fields if they require validation, and to methods
 * if one of the parameters or return value require validation.
 *
 * @author Denis Stepanov
 * @since 4.0.0
 */
@Internal
public class ValidationVisitor implements TypeElementVisitor<Object, Object> {

    private static final String ANN_CASCADE = "io.micronaut.validation.annotation.ValidatedElement";
    private static final String ANN_CONSTRAINT = "jakarta.validation.Constraint";
    private static final String ANN_VALID = "jakarta.validation.Valid";
    // the types an array is assignable to, besides arrays (JLS 4.10.3)
    private static final Set<String> ARRAY_SUPERTYPES = Set.of(Object.class.getName(), Cloneable.class.getName(), java.io.Serializable.class.getName());

    private ClassElement classElement;
    private final Set<Object> visited = new HashSet<>();

    @Override
    public Set<String> getSupportedAnnotationNames() {
        return Set.of("jakarta.validation.*");
    }

    @Override
    public int getOrder() {
        return 10; // Should run before ConfigurationReaderVisitor
    }

    @NonNull
    @Override
    public VisitorKind getVisitorKind() {
        return VisitorKind.ISOLATING;
    }

    @Override
    public void visitClass(ClassElement element, VisitorContext context) {
        visited.clear();
        classElement = element;
        if (classElement.isInterface() && classElement.hasAnnotation("jakarta.validation.GroupSequence")) {
            classElement.annotate(Introspected.class);
        }
    }

    @Override
    public void visitConstructor(ConstructorElement element, VisitorContext context) {
        if (classElement == null) {
            return;
        }
        if (!visited.add(element)) {
            return;
        }
        boolean parametersRequireValidation = parametersRequireValidation(element, true, context);
        boolean returnTypeRequiresValidation = visitElementValidationAndMarkForValidationIfNeeded(element.getReturnType(), true);
        if (returnTypeRequiresValidation || parametersRequireValidation) {
            element.annotate(RequiresValidation.class);
            classElement.annotate(RequiresValidation.class);
        }
    }

    @Override
    public void visitMethod(MethodElement element, VisitorContext context) {
        if (classElement == null || element.hasStereotype(Vetoed.class)) {
            return;
        }
        if (!visited.add(element)) {
            return;
        }

        element.getOverriddenMethods().forEach(m -> inheritAnnotationsForMethod(element, m, context));

        boolean isPrivate = element.isPrivate();
        boolean isAbstract = element.getOwningType().isInterface() || element.getOwningType().isAbstract();
        boolean requireOnConstraint = isAbstract || !isPrivate;

        boolean parametersRequireValidation = parametersRequireValidation(element, requireOnConstraint, context);
        boolean returnTypeRequiresValidation = visitElementValidationAndMarkForValidationIfNeeded(element.getReturnType(), copiedDeclaration(element, element.getMethodAnnotationMetadata(), context), requireOnConstraint)
            || markArrayReturnTypeOfDeclaration(element, requireOnConstraint, context);
        boolean methodAnnotatedForValidation = returnTypeRequiresValidation(element, true);
        if (parametersRequireValidation || returnTypeRequiresValidation || methodAnnotatedForValidation) {
            if (isPrivate) {
                throw new ProcessingException(element, "Method annotated for validation but is declared private. Change the method to be non-private in order for AOP advice to be applied.");
            } else {
                element.annotate(RequiresValidation.class);
                classElement.annotate(RequiresValidation.class);
            }
        }
    }

    @Override
    public void visitField(FieldElement element, VisitorContext context) {
        if (classElement == null) {
            return;
        }
        if (!visited.add(element)) {
            return;
        }
        if (visitElementValidationAndMarkForValidationIfNeeded(element, copiedDeclaration(element, element.getAnnotationMetadata(), context), true)) {
            element.annotate(RequiresValidation.class);
            classElement.annotate(RequiresValidation.class);
        }
    }

    private boolean parametersRequireValidation(MethodElement element, boolean requireOnConstraint, VisitorContext context) {
        boolean requiredValidation = false;
        for (ParameterElement parameter : element.getParameters()) {
            // Make sure `visitElementValidationAndMarkForValidationIfNeeded` is invoked for all parameters to mark it of cascading
            boolean requiresValidationForParameter = visitElementValidationAndMarkForValidationIfNeeded(parameter, copiedDeclaration(parameter, parameter.getAnnotationMetadata(), context), requireOnConstraint);
            requiredValidation |= requiresValidationForParameter;
        }
        return requiredValidation;
    }

    /**
     * The annotations of a declaration that javac may have copied to the innermost component type of its array
     * type: none where javac copied none, as for a component type written as a qualified name, whose annotations
     * are its own whatever their values, and otherwise only those written on the declaration. An override is given
     * the annotations of the method it overrides, as the {@code @NotEmpty} of an unannotated override of
     * {@code @NotEmpty java.util.@NotEmpty List<String>[] lists()}, but javac copied none of them to its component
     * type, which inherits the overridden component's own.
     *
     * @param element The method, for its return type, the parameter or the field
     * @param declaration The annotations of the declaration
     * @param context The visitor context
     * @return The annotations javac may have copied
     */
    private static AnnotationMetadata copiedDeclaration(Element element, AnnotationMetadata declaration, VisitorContext context) {
        // a declaration with neither a constraint nor @Valid has nothing to remove from the component
        boolean validated = declaration.hasStereotype(ANN_CONSTRAINT) || declaration.hasStereotype(ANN_VALID);
        if (!validated || context.getLanguage() != VisitorContext.Language.JAVA) {
            return declaration;
        }
        if (!JavacDeclarationCopies.copiedToComponent(element, context)) {
            return AnnotationMetadata.EMPTY_METADATA;
        }
        Set<String> written = JavacDeclarationCopies.writtenAnnotations(element);
        if (written == null) {
            return declaration;
        }
        List<AnnotationValue<?>> own = inheritedComponentValues(element, declaration, context);
        own.addAll(ownOnComponentOfClassFile(element, declaration, context));
        return new WrittenDeclaration(declaration, written, own);
    }

    /**
     * The values of the annotations of a declaration read from a class file that the innermost component type of its
     * array type has as its own besides javac's copy, as the {@code @NotEmpty} of
     * {@code @NotEmpty java.util.@NotEmpty List<String>[]}: the class file has it twice on the component. Those of a
     * declaration whose annotations do not match the ones written on it, one for one, are taken for copies.
     *
     * @param element The method, for its return type, the parameter or the field
     * @param declaration The annotations of the declaration
     * @param context The visitor context
     * @return The values that are the component's own too
     */
    private static List<AnnotationValue<?>> ownOnComponentOfClassFile(Element element, AnnotationMetadata declaration, VisitorContext context) {
        List<AnnotationValue<?>> own = new ArrayList<>();
        JavacDeclarationCopies.ownOnComponent(element, context).forEach((name, flags) -> {
            List<? extends AnnotationValue<?>> values = declaration.getAnnotationValuesByName(name);
            if (values.size() != flags.length) {
                return;
            }
            for (int i = 0; i < flags.length; i++) {
                if (flags[i]) {
                    own.add(values.get(i));
                }
            }
        });
        return own;
    }

    /**
     * The values of the annotations of a declaration that the innermost component type of an array an element
     * overrides has as its own: the {@code @NotEmpty} of an override {@code @NotEmpty List<String>[] lists()} of
     * {@code java.util.@NotEmpty List<String>[] lists()}. javac copied the override's to its component type, where
     * the copy stands for the inherited one too, as in {@code @NotEmpty java.util.@NotEmpty List<String>[]}. Of a
     * repeatable constraint only the values the component has are, as the {@code @Size(max = 2)} of an override
     * {@code @Size(min = 1) @Size(max = 2) List<String>[]} of {@code java.util.@Size(max = 2) List<String>[]}, whatever
     * the order they are written in.
     *
     * @param element The method, for its return type, or the parameter
     * @param declaration The annotations of the declaration
     * @param context The visitor context
     * @return The values that are the overridden component's own
     */
    private static List<AnnotationValue<?>> inheritedComponentValues(Element element, AnnotationMetadata declaration, VisitorContext context) {
        List<AnnotationValue<?>> values = new ArrayList<>();
        if (element instanceof MethodElement method) {
            for (MethodElement parent : method.getOverriddenMethods()) {
                addOwnComponentValues(method.getReturnType(), parent, parent.getReturnType(), parent.getMethodAnnotationMetadata(), declaration, context, values);
            }
        } else if (element instanceof ParameterElement parameter) {
            MethodElement method = parameter.getMethodElement();
            int index = parameterIndex(method, parameter);
            for (MethodElement parent : method.getOverriddenMethods()) {
                ParameterElement[] parentParameters = parent.getParameters();
                if (index >= 0 && index < parentParameters.length) {
                    ParameterElement parentParameter = parentParameters[index];
                    addOwnComponentValues(typeUse(parameter), parentParameter, typeUse(parentParameter), parentParameter.getAnnotationMetadata(), declaration, context, values);
                }
            }
        }
        return values;
    }

    private static int parameterIndex(MethodElement method, ParameterElement parameter) {
        ParameterElement[] parameters = method.getParameters();
        for (int i = 0; i < parameters.length; i++) {
            if (parameters[i].getName().equals(parameter.getName())) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Adds the values of the annotations of a declaration that the innermost component type of the array it
     * overrides has as its own, when the arrays have as many dimensions.
     *
     * @param type The array type of the override
     * @param parentElement The method or parameter overridden
     * @param parentType Its array type
     * @param parentDeclaration The annotations of its declaration
     * @param declaration The annotations of the override's declaration
     * @param context The visitor context
     * @param values The values to add to
     */
    private static void addOwnComponentValues(ClassElement type, Element parentElement, ClassElement parentType, AnnotationMetadata parentDeclaration,
                                              AnnotationMetadata declaration, VisitorContext context, List<AnnotationValue<?>> values) {
        if (!type.isArray() || !parentType.isArray() || type.getArrayDimensions() != parentType.getArrayDimensions()) {
            return;
        }
        ClassElement component = parentType;
        while (component.isArray()) {
            component = component.fromArray();
        }
        AnnotationMetadata metadata = component.getTypeAnnotationMetadata();
        List<AnnotationValue<?>> own = validationAnnotationValues(metadata);
        List<AnnotationValue<?>> copies = copiedValues(metadata, copiedDeclaration(parentElement, parentDeclaration, context));
        List<AnnotationValue<?>> declared = validationAnnotationValues(declaration);
        own.removeIf(value -> AnnotationValues.containsSame(copies, value) || !AnnotationValues.containsSame(declared, value));
        values.addAll(own);
    }

    /**
     * Marks for cascading an array return type whose method's declaration has a constraint or
     * {@link jakarta.validation.Valid}, which Bean Validation applies to the array: the {@code @Valid} an unannotated
     * override of {@code @Valid Person[] people()} inherits on its method. javac copied the overridden method's to the
     * component type of its own return type only, so the override's return type has none of its own that would mark it.
     * Only javac copies a declaration's annotations to the component type.
     *
     * @param method The method
     * @param requireOnConstraint Whether a constraint requires validation
     * @param context The visitor context
     * @return Whether the return type requires validation
     */
    private boolean markArrayReturnTypeOfDeclaration(MethodElement method, boolean requireOnConstraint, VisitorContext context) {
        ClassElement returnType = method.getReturnType();
        if (context.getLanguage() != VisitorContext.Language.JAVA || !returnType.isArray() || !returnTypeRequiresValidation(method, requireOnConstraint)) {
            return false;
        }
        try {
            returnType.annotate(ANN_CASCADE);
            returnType.annotate(RequiresValidation.class);
        } catch (IllegalStateException ex) {
            // workaround Groovy bug
        }
        return true;
    }

    private boolean returnTypeRequiresValidation(MethodElement e, boolean requireOnConstraint) {
        MutableAnnotationMetadataDelegate<AnnotationMetadata> methodAnnotationMetadata = e.getMethodAnnotationMetadata();
        return methodAnnotationMetadata.hasStereotype(ANN_VALID) || (requireOnConstraint && methodAnnotationMetadata.hasStereotype(ANN_CONSTRAINT));
    }

    private boolean visitElementValidationAndMarkForValidationIfNeeded(TypedElement e, boolean requireOnConstraint) {
        // a type argument or a constructor's type, which no declaration annotation is copied to
        return visitElementValidationAndMarkForValidationIfNeeded(e, AnnotationMetadata.EMPTY_METADATA, requireOnConstraint);
    }

    /**
     * Visits an element.
     *
     * @param e The element
     * @param declaration The annotations of the declaration the element is the type of, a method's for its return type
     * @param requireOnConstraint Whether a constraint requires validation
     * @return Whether the element requires validation
     */
    private boolean visitElementValidationAndMarkForValidationIfNeeded(TypedElement e, AnnotationMetadata declaration, boolean requireOnConstraint) {
        boolean requiresTypeValidation = visitTypedElementValidationAndMarkForValidationIfNeeded(e, declaration, requireOnConstraint);

        AnnotationMetadata annotationMetadata;
        if (e instanceof ClassElement ce) {
            annotationMetadata = typeAnnotationMetadata(ce);
            markConstrainedComponents(ce, declaration, requireOnConstraint);
        } else {
            annotationMetadata = e.getAnnotationMetadata();
        }
        boolean requiresValidation = (requireOnConstraint && annotationMetadata.hasStereotype(ANN_CONSTRAINT))
            || annotationMetadata.hasStereotype(ANN_VALID)
            || requiresTypeValidation;
        if (requiresValidation) {
            try {
                e.annotate(ANN_CASCADE);
                e.annotate(RequiresValidation.class);
            } catch (IllegalStateException ex) {
                // workaround Groovy bug
            }
        }
        return requiresValidation;
    }

    /**
     * The type annotations of a type use. Each dimension of an array keeps its own type annotations, and a
     * constraint or {@link jakarta.validation.Valid} written before an array type, as on a method returning
     * {@code @Valid Movie[]}, annotates its component type: Bean Validation reads it as an annotation of the
     * array, so the annotations of every dimension and of the component type count.
     *
     * @param type The type use
     * @return Its type annotations, with those of every dimension and the component type of an array
     */
    private static AnnotationMetadata typeAnnotationMetadata(ClassElement type) {
        if (!type.isArray()) {
            return type.getTypeAnnotationMetadata();
        }
        List<AnnotationMetadata> dimensions = new ArrayList<>();
        ClassElement dimension = type;
        dimensions.add(dimension.getTypeAnnotationMetadata());
        while (dimension.isArray()) {
            dimension = dimension.fromArray();
            dimensions.add(dimension.getTypeAnnotationMetadata());
        }
        return new AnnotationMetadataHierarchy(dimensions.toArray(AnnotationMetadata[]::new));
    }

    /**
     * Marks the component types of an array that are validated as elements: those written with a constraint or
     * {@link jakarta.validation.Valid} of their own, as the {@code String @NotEmpty []} of
     * {@code String[] @NotEmpty []}, and the dimensions between them and the array, as the {@code String[]} of
     * {@code String[][] @NotEmpty []}, through which validation reaches them.
     * <p>
     * javac copies an annotation written before the type of a declaration, the {@code @NotEmpty} of
     * {@code @NotEmpty String[] names()}, to the innermost component type, never to a dimension. Bean Validation
     * applies that one to the array, so on the innermost component type an annotation of the declaration is
     * not one of its own. In a type argument nothing is copied, so in {@code List<@Size(min = 2) String @Size(min = 1) []>}
     * the component's constraint is its own.
     * <p>
     * An innermost component whose type arguments are validated, as the {@code List<@NotBlank String>} of
     * {@code List<@NotBlank String>[][]}, is validated as an element too, and so are the dimensions above it.
     * The annotations javac copied to an innermost component that is validated, the {@code @Size} of
     * {@code @Size(min = 2) List<@NotBlank String>[] names()}, are removed from it, so that they apply to the
     * array alone and not to each element.
     *
     * @param type The type use
     * @param declaration The annotations of the declaration the type is the type of
     * @param requireOnConstraint Whether a constraint requires validation
     */
    private void markConstrainedComponents(ClassElement type, AnnotationMetadata declaration, boolean requireOnConstraint) {
        if (!type.isArray()) {
            return;
        }
        List<ClassElement> components = new ArrayList<>();
        int validated = 0;
        ClassElement component = type;
        while (component.isArray()) {
            component = component.fromArray();
            components.add(component);
            if (isValidatedComponent(component, declaration, requireOnConstraint)) {
                validated = components.size();
            }
        }
        for (ClassElement validatedComponent : components.subList(0, validated)) {
            markValidatedComponent(validatedComponent, declaration);
        }
    }

    /**
     * Whether a component type of an array is validated as an element: written with a constraint or
     * {@link jakarta.validation.Valid} of its own or, for the innermost component, with type arguments that are
     * validated. Every type argument of the innermost component is visited, so that each one validated is marked.
     *
     * @param component The component type
     * @param declaration The annotations of the declaration the array is the type of
     * @param requireOnConstraint Whether a constraint requires validation
     * @return Whether it is validated
     */
    private boolean isValidatedComponent(ClassElement component, AnnotationMetadata declaration, boolean requireOnConstraint) {
        AnnotationMetadata metadata = component.getTypeAnnotationMetadata();
        List<String> own = new ArrayList<>(metadata.getAnnotationNamesByStereotype(ANN_VALID));
        if (requireOnConstraint) {
            own.addAll(metadata.getAnnotationNamesByStereotype(ANN_CONSTRAINT));
        }
        if (component.isArray()) {
            return !own.isEmpty();
        }
        own.removeAll(copiedFromDeclaration(metadata, declaration));
        boolean typeArgumentsValidated = false;
        for (ClassElement typeArgument : component.getTypeArguments().values()) {
            typeArgumentsValidated |= visitElementValidationAndMarkForValidationIfNeeded(typeArgument, requireOnConstraint);
        }
        return !own.isEmpty() || typeArgumentsValidated;
    }

    /**
     * Marks a component type of an array for cascading and, for the innermost component, removes the annotations
     * javac copied to it from the declaration, which belong to the array.
     *
     * @param component The component type
     * @param declaration The annotations of the declaration the array is the type of
     */
    private static void markValidatedComponent(ClassElement component, AnnotationMetadata declaration) {
        try {
            component.annotate(ANN_CASCADE);
            if (!component.isArray()) {
                removeCopies(component, declaration);
            }
        } catch (IllegalStateException ex) {
            // workaround Groovy bug
        }
    }

    /**
     * Removes from an array's innermost component type the values javac copied to it from the declaration, keeping
     * those of its own beside them: the {@code @Size(max = 4)} an override {@code @Size(min = 3) List<String>[]} of
     * {@code java.util.@Size(max = 4) List<String>[]} inherits beside the copy of its {@code @Size(min = 3)}.
     *
     * @param component The innermost component type
     * @param declaration The annotations of the declaration the array is the type of
     */
    private static void removeCopies(ClassElement component, AnnotationMetadata declaration) {
        AnnotationMetadata metadata = component.getTypeAnnotationMetadata();
        for (String name : validationAnnotationNames(declaration)) {
            List<? extends AnnotationValue<?>> values = metadata.getAnnotationValuesByName(name);
            List<AnnotationValue<?>> kept = new ArrayList<>(values);
            AnnotationValues.removeSame(kept, declaration.getAnnotationValuesByName(name));
            if (kept.size() < values.size()) {
                component.removeAnnotation(name);
                kept.forEach(component::annotate);
            }
        }
    }

    /**
     * The constraints and {@link jakarta.validation.Valid} of an array's innermost component type that javac copied
     * from the declaration, with no value of the component's own beside the copies: those the declaration has with the
     * same values. Where javac copied nothing, as to the {@code java.util.List} of
     * {@code @Size(min = 2) java.util.@Size(min = 2) List<String>[] names()}, the declaration is given as empty, and a
     * constraint written on the component type is its own whatever its values.
     *
     * @param component The type annotations of the innermost component type
     * @param declaration The annotations of the declaration the array is the type of
     * @return The names of the annotations javac copied
     */
    private static List<String> copiedFromDeclaration(AnnotationMetadata component, AnnotationMetadata declaration) {
        List<String> names = validationAnnotationNames(declaration);
        // the type annotations do not report hasAnnotation, so compare what each holds
        names.removeIf(name -> {
            List<? extends AnnotationValue<?>> values = component.getAnnotationValuesByName(name);
            List<? extends AnnotationValue<?>> declared = declaration.getAnnotationValuesByName(name);
            return values.isEmpty() || !values.stream().allMatch(value -> AnnotationValues.containsSame(declared, value));
        });
        return names;
    }

    /**
     * The values of the constraints and {@link jakarta.validation.Valid} of an array's innermost component type that
     * javac copied from the declaration: those the declaration has too.
     *
     * @param component The type annotations of the innermost component type
     * @param declaration The annotations of the declaration the array is the type of
     * @return The values javac copied
     */
    private static List<AnnotationValue<?>> copiedValues(AnnotationMetadata component, AnnotationMetadata declaration) {
        List<AnnotationValue<?>> copied = new ArrayList<>();
        for (String name : validationAnnotationNames(declaration)) {
            List<? extends AnnotationValue<?>> declared = declaration.getAnnotationValuesByName(name);
            for (AnnotationValue<?> value : component.getAnnotationValuesByName(name)) {
                if (AnnotationValues.containsSame(declared, value)) {
                    copied.add(value);
                }
            }
        }
        return copied;
    }

    private static List<String> validationAnnotationNames(AnnotationMetadata metadata) {
        List<String> names = new ArrayList<>(metadata.getAnnotationNamesByStereotype(ANN_VALID));
        names.addAll(metadata.getAnnotationNamesByStereotype(ANN_CONSTRAINT));
        return names;
    }

    private static List<AnnotationValue<?>> validationAnnotationValues(AnnotationMetadata metadata) {
        List<AnnotationValue<?>> values = new ArrayList<>();
        for (String name : validationAnnotationNames(metadata)) {
            values.addAll(metadata.getAnnotationValuesByName(name));
        }
        return values;
    }

    private boolean visitTypedElementValidationAndMarkForValidationIfNeeded(TypedElement e, AnnotationMetadata declaration, boolean requireOnConstraint) {
        boolean requires = false;
        ClassElement genericType = e.getGenericType();
        for (ClassElement typeArgument : genericType.getTypeArguments().values()) {
            // Make sure `visitElementValidationAndMarkForValidationIfNeeded` is invoked on all type arguments to mark it of cascading
            boolean requiresForType = visitElementValidationAndMarkForValidationIfNeeded(typeArgument, requireOnConstraint);
            requires |= requiresForType;
        }
        if (!genericType.equals(e)) {
            requires |= visitElementValidationAndMarkForValidationIfNeeded(genericType, declaration, requireOnConstraint);
        }
        return requires;
    }

    /**
     * Method that makes sure that all the annotations are inherited from parent.
     * In particular, type arguments annotations are not inherited by default.
     * <p>
     * Of the parent's declarations only what javac may have copied to an array's innermost component type is given,
     * as {@link #copiedDeclaration} reads it from the parent's source, so that a constraint written on the component
     * type itself with the declaration's values, as the second {@code @NotEmpty} of
     * {@code @NotEmpty java.util.@NotEmpty List<String>[]}, is inherited too.
     *
     * @param method The method
     * @param parent The method it overrides
     * @param context The visitor context
     */
    private void inheritAnnotationsForMethod(MethodElement method, MethodElement parent, VisitorContext context) {
        ParameterElement[] methodParameters = method.getParameters();
        ParameterElement[] parentParameters = parent.getParameters();

        for (int i = 0; i < methodParameters.length; ++i) {
            ParameterElement parentParameter = parentParameters[i];
            inheritAnnotationsForParameter(methodParameters[i], parentParameter, copiedDeclaration(parentParameter, parentParameter.getAnnotationMetadata(), context));
        }
        inheritAnnotationsForParameter(method.getReturnType(), parent.getReturnType(), copiedDeclaration(parent, parent.getMethodAnnotationMetadata(), context));
    }

    /**
     * Method that makes sure that all the annotations are inherited from parent.
     * In particular, type arguments annotations are not inherited by default.
     *
     * @param element The element
     * @param parentElement The element it overrides
     * @param parentDeclaration The annotations of the declaration the parent element is the type of, a method's for
     * its return type, which javac copied to the innermost component type of an array
     */
    private void inheritAnnotationsForParameter(TypedElement element, TypedElement parentElement, AnnotationMetadata parentDeclaration) {
        ClassElement type = typeUse(element);
        ClassElement parentType = typeUse(parentElement);
        boolean sameType = element.getType().equals(parentElement.getType());
        if (!sameType && !isCovariantArray(type, parentType)) {
            return;
        }
        boolean arrays = type.isArray() && parentType.isArray();
        if (!arrays || !(element instanceof ClassElement)) {
            // a declaration, or a type use that is not an array: the type annotations of an array are its own
            inheritAnnotations(element, element, parentElement, List.of());
        }
        if (!arrays) {
            inheritAnnotationsForTypeArguments(type, parentType);
            return;
        }
        // the legacy metadata of an array type is that of its innermost component type: each dimension has its own
        inheritAnnotations(type, type.getTypeAnnotationMetadata(), parentType.getTypeAnnotationMetadata(), List.of());
        inheritAnnotationsForArrayComponents(type, parentType, parentDeclaration);
    }

    /**
     * Whether an array type overrides another as a covariant return type, as {@code String[][]} overrides
     * {@code Object[] @NotEmpty []} or {@code Cloneable @NotEmpty []}: it has at least as many dimensions, and its
     * component type at the other's innermost level is assignable to the other's innermost component type, which for
     * an array is {@code Object}, {@code Cloneable} or {@code Serializable}.
     *
     * @param type The array type of the overriding method
     * @param parentType The array type of the overridden method
     * @return Whether it is a covariant array
     */
    private static boolean isCovariantArray(ClassElement type, ClassElement parentType) {
        if (!type.isArray() || !parentType.isArray() || type.getArrayDimensions() < parentType.getArrayDimensions()) {
            return false;
        }
        ClassElement component = type;
        ClassElement parentComponent = parentType;
        while (parentComponent.isArray()) {
            component = component.fromArray();
            parentComponent = parentComponent.fromArray();
        }
        if (component.isArray()) {
            // isAssignable would check the class of the array's innermost component, not the array
            return ARRAY_SUPERTYPES.contains(parentComponent.getName());
        }
        return component.isAssignable(parentComponent);
    }

    /**
     * The type use of an element, with its type annotations. The generic type of a class element is its
     * {@link ClassElement#getType() type}, which has none.
     *
     * @param element The element
     * @return The type use
     */
    private static ClassElement typeUse(TypedElement element) {
        return element instanceof ClassElement classElement ? classElement : element.getGenericType();
    }

    /**
     * Inherits the constraints and {@link jakarta.validation.Valid} of the component types of an array, as the
     * {@code @NotEmpty} of {@code String[] @NotEmpty []}, each onto the component of the same dimension, and those
     * of the type arguments of the innermost component type.
     * <p>
     * javac copies an annotation written before the type of a declaration to the innermost component type. That one
     * belongs to the array, as {@link #markConstrainedComponents} reads it, so it is not inherited onto the component;
     * one written on the component type itself, with other values, is.
     *
     * @param type The array type
     * @param parentType The array type it overrides
     * @param parentDeclaration The annotations of the declaration the parent type is the type of
     */
    private void inheritAnnotationsForArrayComponents(ClassElement type, ClassElement parentType, AnnotationMetadata parentDeclaration) {
        ClassElement component = type;
        ClassElement parentComponent = parentType;
        while (component.isArray() && parentComponent.isArray()) {
            component = component.fromArray();
            parentComponent = parentComponent.fromArray();
            List<AnnotationValue<?>> copied = parentComponent.isArray()
                ? List.of()
                : copiedValues(parentComponent.getTypeAnnotationMetadata(), parentDeclaration);
            inheritAnnotations(component, component.getTypeAnnotationMetadata(), parentComponent.getTypeAnnotationMetadata(), copied);
        }
        if (!component.isArray() && !parentComponent.isArray() && component.getName().equals(parentComponent.getName())) {
            // the type arguments of a covariant component type of another class are not matched to the other's
            inheritAnnotationsForTypeArguments(component, parentComponent);
        }
    }

    private void inheritAnnotationsForTypeArguments(ClassElement type, ClassElement parentType) {
        Map<String, ClassElement> typeArguments = type.getTypeArguments();
        Map<String, ClassElement> parentTypeArguments = parentType.getTypeArguments();
        if (typeArguments.size() != parentTypeArguments.size()) {
            return;
        }
        for (var entry : typeArguments.entrySet()) {
            ClassElement parentTypeArgument = parentTypeArguments.get(entry.getKey());
            if (parentTypeArgument != null) {
                // nothing is copied from a declaration to a type argument
                inheritAnnotationsForParameter(entry.getValue(), parentTypeArgument, AnnotationMetadata.EMPTY_METADATA);
            }
        }
    }

    /**
     * Annotates an element with the constraints and {@link jakarta.validation.Valid} of the parent it does not have.
     * Of a repeatable constraint the element has as well, as the {@code @Size(min = 2)} of a parent's
     * {@code String[] @Size(min = 2) []} beside the {@code @Size(max = 4)} of an override's
     * {@code String[] @Size(max = 4) []}, the values it does not have are added, since the constraints of a return
     * value apply together, each once: of the parent's values that are the same only the first is.
     *
     * @param element The element
     * @param annotations The annotations of the element
     * @param parentAnnotations The annotations of the parent
     * @param excluded The values not to inherit, javac's copies of the parent's declaration
     */
    private static void inheritAnnotations(Element element, AnnotationMetadata annotations, AnnotationMetadata parentAnnotations, List<AnnotationValue<?>> excluded) {
        Stream.concat(
                parentAnnotations.getAnnotationNamesByStereotype(ANN_CONSTRAINT).stream(),
                parentAnnotations.getAnnotationNamesByStereotype(ANN_VALID).stream()
            )
            .forEach(name -> {
                // the type annotations do not report hasAnnotation, so look for the values
                List<? extends AnnotationValue<?>> own = annotations.getAnnotationValuesByName(name);
                if (!own.isEmpty() && !parentAnnotations.isRepeatableAnnotation(name)) {
                    return;
                }
                // a class file has javac's copy on the component beside a constraint written there the same, as
                // @Size(min = 0, max = 2) java.util.@Size(max = 2) List<String>[]: one of them is inherited
                List<AnnotationValue<?>> present = new ArrayList<>(own);
                for (AnnotationValue<?> value : parentAnnotations.getAnnotationValuesByName(name)) {
                    if (!AnnotationValues.containsSame(present, value) && !AnnotationValues.containsSame(excluded, value)) {
                        present.add(value);
                        try {
                            element.annotate(value);
                        } catch (IllegalStateException ex) {
                            // workaround Groovy bug
                        }
                    }
                }
            });
    }

    /**
     * The annotations of a declaration that javac copied to the innermost component type of its array type, as
     * {@link #copiedFromDeclaration}, {@link #copiedValues} and {@link #removeCopies} read them, by stereotype and by
     * name: those written on it, less the values the component type has as its own besides the copy, those of the
     * array it overrides and, read from a class file, those written on the component type.
     */
    private static final class WrittenDeclaration implements AnnotationMetadataDelegate {
        private final AnnotationMetadata declaration;
        private final Set<String> written;
        private final List<AnnotationValue<?>> ownOnComponent;

        WrittenDeclaration(AnnotationMetadata declaration, Set<String> written, List<AnnotationValue<?>> ownOnComponent) {
            this.declaration = declaration;
            this.written = written;
            this.ownOnComponent = ownOnComponent;
        }

        @Override
        public AnnotationMetadata getAnnotationMetadata() {
            return declaration;
        }

        @Override
        public @NonNull List<String> getAnnotationNamesByStereotype(@Nullable String stereotype) {
            return declaration.getAnnotationNamesByStereotype(stereotype).stream()
                .filter(name -> !getAnnotationValuesByName(name).isEmpty())
                .toList();
        }

        @Override
        public <T extends Annotation> @NonNull List<AnnotationValue<T>> getAnnotationValuesByName(@Nullable String annotationType) {
            if (annotationType == null || !written.contains(annotationType)) {
                return List.of();
            }
            List<AnnotationValue<T>> values = new ArrayList<>(declaration.getAnnotationValuesByName(annotationType));
            AnnotationValues.removeSame(values, ownOnComponent);
            return values;
        }
    }
}
