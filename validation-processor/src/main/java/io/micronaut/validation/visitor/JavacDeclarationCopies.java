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

import com.sun.source.tree.AnnotatedTypeTree;
import com.sun.source.tree.ArrayTypeTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.ParameterizedTypeTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.Trees;
import io.micronaut.annotation.processing.visitor.JavaNativeElement;
import io.micronaut.annotation.processing.visitor.JavaVisitorContext;
import io.micronaut.inject.ast.Element;
import io.micronaut.inject.visitor.VisitorContext;

import javax.annotation.processing.ProcessingEnvironment;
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
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Map;

/**
 * Whether javac copied the annotations of a declaration of an array type to the innermost component type. javac copies
 * every annotation of the declaration that applies to types too, unless the component type is written as a qualified
 * name, as {@code java.util.List} in {@code @NotEmpty java.util.@NotEmpty List<String>[]}, which only an annotation
 * written on it annotates. The source tells: a component type written with annotations of its own was given no copy.
 * Without the source tree, javac's model tells where the declaration's annotations have values: a copy shares them,
 * where one written on the type has values of its own, equal or not.
 * <p>
 * Loaded only by javac, which has the classes of the Java annotation processor.
 */
final class JavacDeclarationCopies {
    private static final String JAVAC_PACKAGE = "com.sun.tools.javac.";
    private static final int MAX_WRAPPERS = 4;

    private JavacDeclarationCopies() {
    }

    /**
     * Whether javac copied the annotations of a declaration to the innermost component type of its array type. True
     * where neither the source nor javac's model can tell: for an element read from a class file, whose annotations are
     * read one by one, or compiled by another compiler, and, without the source tree, where the declaration's
     * annotations that apply to types have no values of their own, so that a copy and one written on the type are alike.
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
        ProcessingEnvironment environment = javaContext.getProcessingEnv();
        if (!isReadFromSource(declaration, environment.getElementUtils())) {
            return true;
        }
        Boolean written = componentWrittenWithAnnotations(declaration, environment);
        if (written != null) {
            return !written;
        }
        while (type instanceof ArrayType array) {
            type = array.getComponentType();
        }
        return sharesValues(declaration, type);
    }

    /**
     * Whether the innermost component type of the declaration's array type is written with annotations of its own, as
     * {@code java.util.@NotEmpty List}, read from the source tree. None when the tree cannot be had.
     */
    private static Boolean componentWrittenWithAnnotations(javax.lang.model.element.Element declaration, ProcessingEnvironment environment) {
        Trees trees = trees(environment);
        if (trees == null) {
            return null;
        }
        Tree tree;
        try {
            tree = trees.getTree(declaration);
        } catch (RuntimeException e) {
            return null;
        }
        Tree type;
        if (tree instanceof MethodTree method) {
            type = method.getReturnType();
        } else if (tree instanceof VariableTree variable) {
            type = variable.getType();
        } else {
            return null;
        }
        // the dimensions, with the annotations of each, as the @NotEmpty of String @NotEmpty []
        while (type instanceof ArrayTypeTree || type instanceof AnnotatedTypeTree annotated && annotated.getUnderlyingType() instanceof ArrayTypeTree) {
            type = type instanceof ArrayTypeTree array ? array.getType() : ((AnnotatedTypeTree) type).getUnderlyingType();
        }
        if (type == null) {
            return null;
        }
        // the annotations of java.util.@NotEmpty List<String> are on the type its arguments are given to
        return type instanceof AnnotatedTypeTree
            || type instanceof ParameterizedTypeTree parameterized && parameterized.getType() instanceof AnnotatedTypeTree;
    }

    /**
     * javac's trees, of the processing environment or of the one a build tool wraps in its own, as Gradle does for an
     * incremental annotation processor. None when javac's environment cannot be had.
     */
    private static Trees trees(ProcessingEnvironment environment) {
        ProcessingEnvironment candidate = environment;
        for (int i = 0; candidate != null && i < MAX_WRAPPERS; i++) {
            try {
                return Trees.instance(candidate);
            } catch (RuntimeException e) {
                candidate = wrapped(candidate);
            }
        }
        return null;
    }

    private static ProcessingEnvironment wrapped(ProcessingEnvironment wrapper) {
        for (Class<?> type = wrapper.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (ProcessingEnvironment.class.isAssignableFrom(field.getType())) {
                    try {
                        field.setAccessible(true);
                        return (ProcessingEnvironment) field.get(wrapper);
                    } catch (RuntimeException | IllegalAccessException e) {
                        return null;
                    }
                }
            }
        }
        return null;
    }

    /**
     * Whether the declaration's annotations on the component type share their values, as javac's copies do. True where
     * none has values, as a copy and one written on the type are then alike.
     */
    private static boolean sharesValues(javax.lang.model.element.Element declaration, TypeMirror component) {
        for (AnnotationMirror annotation : declaration.getAnnotationMirrors()) {
            if (!appliesToTypes(annotation)) {
                continue;
            }
            AnnotationMirror onComponent = component.getAnnotationMirrors().stream()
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
