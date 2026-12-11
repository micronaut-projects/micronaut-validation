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

import io.micronaut.annotation.processing.visitor.JavaNativeElement;
import io.micronaut.annotation.processing.visitor.JavaVisitorContext;
import io.micronaut.inject.ast.Element;
import io.micronaut.inject.visitor.VisitorContext;

import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.AnnotationValue;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.Elements;
import javax.tools.JavaFileObject;
import java.lang.annotation.ElementType;
import java.lang.annotation.Target;
import java.util.Arrays;
import java.util.Map;

/**
 * Whether javac copied the annotations of a declaration of an array type to the innermost component type, read from
 * javac's model. javac copies every annotation of the declaration that applies to types too, unless the component type
 * is written as a qualified name, as {@code java.util.List} in {@code @Size(min = 2) java.util.@Size(min = 2) List<String>[]},
 * which only an annotation written on it annotates. A copy shares the values of the declaration's annotation, where one
 * written on the type has values of its own, equal or not.
 * <p>
 * Loaded only by javac, which has the classes of the Java annotation processor.
 */
final class JavacDeclarationCopies {
    private static final String JAVAC_PACKAGE = "com.sun.tools.javac.";

    private JavacDeclarationCopies() {
    }

    /**
     * Whether javac copied the annotations of a declaration to the innermost component type of its array type. True
     * where javac's model cannot tell: for an element read from a class file, whose annotations are read one by one, or
     * compiled by another compiler,
     * and where the declaration's annotations that apply to types have no values of their own, so that a copy and one
     * written on the type are alike.
     *
     * @param element The method, for its return type, the parameter or the field
     * @param context The visitor context
     * @return Whether the declaration's annotations on the innermost component type are copies
     */
    static boolean copiedToComponent(Element element, VisitorContext context) {
        if (!(element.getNativeType() instanceof JavaNativeElement nativeElement) || !(context instanceof JavaVisitorContext javaContext)) {
            return true;
        }
        javax.lang.model.element.Element declaration = nativeElement.element();
        TypeMirror type = declaration instanceof ExecutableElement method ? method.getReturnType() : declaration.asType();
        if (type.getKind() != TypeKind.ARRAY) {
            return true;
        }
        if (!isReadFromSource(declaration, javaContext.getProcessingEnv().getElementUtils())) {
            return true;
        }
        while (type instanceof ArrayType array) {
            type = array.getComponentType();
        }
        for (AnnotationMirror annotation : declaration.getAnnotationMirrors()) {
            if (!appliesToTypes(annotation)) {
                continue;
            }
            AnnotationMirror onComponent = type.getAnnotationMirrors().stream()
                .filter(candidate -> candidate.getAnnotationType().equals(annotation.getAnnotationType()))
                .findFirst()
                .orElse(null);
            if (onComponent == null) {
                // javac copies them all or none
                return false;
            }
            Map<? extends ExecutableElement, ? extends AnnotationValue> values = annotation.getElementValues();
            if (!values.isEmpty()) {
                Map<? extends ExecutableElement, ? extends AnnotationValue> componentValues = onComponent.getElementValues();
                return values.entrySet().stream().allMatch(value -> componentValues.get(value.getKey()) == value.getValue());
            }
        }
        return true;
    }

    /**
     * Whether javac compiles the declaration from its source file, where a copy shares the values of the declaration's
     * annotation. Another compiler may copy otherwise, and may not tell the file.
     */
    private static boolean isReadFromSource(javax.lang.model.element.Element declaration, Elements elements) {
        if (!elements.getClass().getName().startsWith(JAVAC_PACKAGE)) {
            return false;
        }
        try {
            JavaFileObject file = elements.getFileObjectOf(declaration);
            return file != null && file.getKind() == JavaFileObject.Kind.SOURCE;
        } catch (UnsupportedOperationException e) {
            return false;
        }
    }

    private static boolean appliesToTypes(AnnotationMirror annotation) {
        Target target = annotation.getAnnotationType().asElement().getAnnotation(Target.class);
        return target != null && Arrays.asList(target.value()).contains(ElementType.TYPE_USE);
    }
}
