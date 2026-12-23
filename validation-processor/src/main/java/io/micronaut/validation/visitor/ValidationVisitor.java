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
import io.micronaut.core.annotation.AnnotationValue;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Introspected;
import org.jspecify.annotations.NonNull;
import io.micronaut.core.annotation.Vetoed;
import io.micronaut.inject.annotation.AnnotationMetadataHierarchy;
import io.micronaut.inject.ast.ClassElement;
import io.micronaut.inject.ast.ConstructorElement;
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
        boolean parametersRequireValidation = parametersRequireValidation(element, true);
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

        element.getOverriddenMethods().forEach(m -> inheritAnnotationsForMethod(element, m));

        boolean isPrivate = element.isPrivate();
        boolean isAbstract = element.getOwningType().isInterface() || element.getOwningType().isAbstract();
        boolean requireOnConstraint = isAbstract || !isPrivate;

        boolean parametersRequireValidation = parametersRequireValidation(element, requireOnConstraint);
        boolean returnTypeRequiresValidation = visitElementValidationAndMarkForValidationIfNeeded(element.getReturnType(), element.getMethodAnnotationMetadata(), requireOnConstraint);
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
        if (visitElementValidationAndMarkForValidationIfNeeded(element, element.getAnnotationMetadata(), true)) {
            element.annotate(RequiresValidation.class);
            classElement.annotate(RequiresValidation.class);
        }
    }

    private boolean parametersRequireValidation(MethodElement element, boolean requireOnConstraint) {
        boolean requiredValidation = false;
        for (ParameterElement parameter : element.getParameters()) {
            // Make sure `visitElementValidationAndMarkForValidationIfNeeded` is invoked for all parameters to mark it of cascading
            boolean requiresValidationForParameter = visitElementValidationAndMarkForValidationIfNeeded(parameter, parameter.getAnnotationMetadata(), requireOnConstraint);
            requiredValidation |= requiresValidationForParameter;
        }
        return requiredValidation;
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
     * the component's constraint is its own. When the innermost component type is validated for one of its own,
     * the copies of the declaration's annotations are removed from it, so that they do not apply to the elements.
     *
     * @param type The type use
     * @param declaration The annotations of the declaration the type is the type of
     * @param requireOnConstraint Whether a constraint requires validation
     */
    private static void markConstrainedComponents(ClassElement type, AnnotationMetadata declaration, boolean requireOnConstraint) {
        if (!type.isArray()) {
            return;
        }
        List<ClassElement> components = new ArrayList<>();
        List<String> copied = List.of();
        int validated = 0;
        ClassElement component = type;
        while (component.isArray()) {
            component = component.fromArray();
            components.add(component);
            AnnotationMetadata metadata = component.getTypeAnnotationMetadata();
            List<String> own = new ArrayList<>(metadata.getAnnotationNamesByStereotype(ANN_VALID));
            if (requireOnConstraint) {
                own.addAll(metadata.getAnnotationNamesByStereotype(ANN_CONSTRAINT));
            }
            if (!component.isArray()) {
                copied = copiedFromDeclaration(metadata, declaration);
                own.removeAll(copied);
            }
            if (!own.isEmpty()) {
                validated = components.size();
            }
        }
        components.subList(0, validated).forEach(ValidationVisitor::markValidated);
        if (validated == components.size()) {
            // The innermost component is validated for a constraint of its own, as the @NonBlankElement of
            // @Size(min = 2) @NonBlankElement String[] names(): its elements are validated against its annotations,
            // which must not include the copies of the declaration's, applied to the array
            removeAnnotations(components.get(components.size() - 1), copied);
        }
    }

    private static void markValidated(ClassElement component) {
        try {
            component.annotate(ANN_CASCADE);
        } catch (IllegalStateException ex) {
            // workaround Groovy bug
        }
    }

    private static void removeAnnotations(ClassElement component, List<String> annotations) {
        for (String annotation : annotations) {
            try {
                component.removeAnnotation(annotation);
            } catch (IllegalStateException ex) {
                // workaround Groovy bug
            }
        }
    }

    /**
     * The annotations of the innermost component type that are javac's copies of the declaration's.
     *
     * @param component The type annotations of the innermost component type
     * @param declaration The annotations of the declaration
     * @return The names of the copied annotations
     */
    private static List<String> copiedFromDeclaration(AnnotationMetadata component, AnnotationMetadata declaration) {
        // a repeated constraint is read in its container on both sides
        List<String> copied = new ArrayList<>(component.getAnnotationNamesByStereotype(ANN_VALID));
        copied.addAll(component.getAnnotationNamesByStereotype(ANN_CONSTRAINT));
        copied.removeIf(annotation -> !isCopiedFromDeclaration(annotation, component, declaration));
        return copied;
    }

    /**
     * Whether an annotation of the innermost component type is javac's copy of the declaration's: the declaration
     * has the same annotation with the same values. A constraint written on a qualified component type, as the
     * {@code @Size(min = 3)} of {@code @Size(min = 2) java.lang.@Size(min = 3) String[] names()}, is the
     * component's own. One written there with the same values as the declaration's cannot be told from a copy, and
     * is taken for one.
     *
     * @param annotation The annotation name
     * @param component The type annotations of the innermost component type
     * @param declaration The annotations of the declaration
     * @return Whether it is a copy of the declaration's annotation
     */
    private static boolean isCopiedFromDeclaration(String annotation, AnnotationMetadata component, AnnotationMetadata declaration) {
        AnnotationValue<Annotation> declared = declaration.getAnnotation(annotation);
        return declared != null && declared.equals(component.getAnnotation(annotation));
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
     */
    private void inheritAnnotationsForMethod(MethodElement method, MethodElement parent) {
        ParameterElement[] methodParameters = method.getParameters();
        ParameterElement[] parentParameters = parent.getParameters();

        for (int i = 0; i < methodParameters.length; ++i) {
            inheritAnnotationsForParameter(methodParameters[i], parentParameters[i]);
        }
        inheritAnnotationsForParameter(method.getReturnType(), parent.getReturnType());
    }

    /**
     * Method that makes sure that all the annotations are inherited from parent.
     * In particular, type arguments annotations are not inherited by default.
     */
    private void inheritAnnotationsForParameter(TypedElement element, TypedElement parentElement) {
        if (!element.getType().equals(parentElement.getType())) {
            return;
        }
        Stream<String> parentAnnotations = Stream.concat(
            parentElement.getAnnotationNamesByStereotype(ANN_CONSTRAINT).stream(),
            parentElement.getAnnotationNamesByStereotype(ANN_VALID).stream()
        );
        parentAnnotations
            .filter(name -> !element.hasAnnotation(name))
            .flatMap(name -> parentElement.getAnnotationValuesByName(name).stream())
            .forEach(element::annotate);

        Map<String, ClassElement> typeArguments = element.getGenericType().getTypeArguments();
        Map<String, ClassElement> parentTypeArguments = parentElement.getGenericType().getTypeArguments();
        if (typeArguments.size() != parentTypeArguments.size()) {
            return;
        }
        for (var entry : typeArguments.entrySet()) {
            inheritAnnotationsForParameter(entry.getValue(), parentTypeArguments.get(entry.getKey()));
        }
    }
}
