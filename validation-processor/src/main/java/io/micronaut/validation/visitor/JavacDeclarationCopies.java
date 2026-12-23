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
import org.jspecify.annotations.Nullable;

import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.AnnotationValue;
import javax.lang.model.element.TypeElement;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import javax.annotation.processing.ProcessingEnvironment;
import java.lang.reflect.Field;

/**
 * Whether javac copied the annotations of a declaration of an array type to the innermost component type, read from
 * the source. javac copies every annotation of the declaration that applies to types too, unless the component type is
 * written as a qualified name, as {@code java.util.List} in {@code @NotEmpty java.util.@NotEmpty List<String>[]},
 * which only an annotation written on it annotates: a component type written with annotations of its own was given no
 * copy, whatever the values of its annotations.
 * <p>
 * Loaded only by javac, which has the classes of the Java annotation processor.
 */
final class JavacDeclarationCopies {
    private static final int MAX_WRAPPERS = 4;

    private JavacDeclarationCopies() {
    }

    /**
     * Whether javac copied the annotations of a declaration to the innermost component type of its array type: true,
     * unless the source has the component type written with annotations of its own. True too where the source cannot
     * be read, for an element read from a class file or compiled by another compiler.
     *
     * @param element The method, for its return type, the parameter or the field
     * @param context The visitor context
     * @return Whether the declaration's annotations on the innermost component type may be copies
     */
    static boolean copiedToComponent(Element element, VisitorContext context) {
        if (!(element.getNativeType() instanceof JavaNativeElement nativeElement) || !(context instanceof JavaVisitorContext javaContext)) {
            return true;
        }
        Trees trees = trees(javaContext.getProcessingEnv());
        Tree type = trees != null ? declaredType(trees.getTree(nativeElement.element())) : null;
        return type == null || !isWrittenWithAnnotations(innermostComponent(type));
    }

    /**
     * The names of the annotations written on a declaration, the only ones javac copies to the innermost component
     * type of its array type: not those Micronaut adds from the method it overrides. The annotations a repeatable
     * annotation's container holds are named as well as the container. None where the element is not javac's.
     *
     * @param element The method, for its return type, the parameter or the field
     * @return The names of the annotations written on it, if known
     */
    static @Nullable Set<String> writtenAnnotations(Element element) {
        if (!(element.getNativeType() instanceof JavaNativeElement nativeElement)) {
            return null;
        }
        Set<String> names = new HashSet<>();
        for (AnnotationMirror mirror : nativeElement.element().getAnnotationMirrors()) {
            addName(mirror, names);
            for (AnnotationValue value : mirror.getElementValues().values()) {
                addContainedNames(value, names);
            }
        }
        return names;
    }

    /**
     * Names the annotations a member of an annotation holds, as the value of a repeatable annotation's container.
     */
    private static void addContainedNames(AnnotationValue value, Set<String> names) {
        if (!(value.getValue() instanceof List<?> values)) {
            return;
        }
        for (Object contained : values) {
            if (contained instanceof AnnotationValue containedValue && containedValue.getValue() instanceof AnnotationMirror containedMirror) {
                addName(containedMirror, names);
            }
        }
    }

    private static void addName(AnnotationMirror mirror, Set<String> names) {
        if (mirror.getAnnotationType().asElement() instanceof TypeElement type) {
            names.add(type.getQualifiedName().toString());
        }
    }

    private static @Nullable Tree declaredType(@Nullable Tree declaration) {
        if (declaration instanceof MethodTree method) {
            return method.getReturnType();
        }
        return declaration instanceof VariableTree variable ? variable.getType() : null;
    }

    /**
     * The innermost component type of an array type, past every dimension and its annotations, as the
     * {@code @NotEmpty} of {@code String @NotEmpty []}.
     */
    private static Tree innermostComponent(Tree type) {
        Tree component = type;
        while (true) {
            if (component instanceof ArrayTypeTree array) {
                component = array.getType();
            } else if (component instanceof AnnotatedTypeTree annotated && annotated.getUnderlyingType() instanceof ArrayTypeTree array) {
                component = array;
            } else {
                return component;
            }
        }
    }

    /**
     * Whether a type is written with annotations, as {@code java.util.@NotEmpty List<String>}, whose annotations are
     * on the type its arguments are given to.
     */
    private static boolean isWrittenWithAnnotations(Tree type) {
        Tree annotated = type instanceof ParameterizedTypeTree parameterized ? parameterized.getType() : type;
        return annotated instanceof AnnotatedTypeTree;
    }

    /**
     * javac's trees, of the processing environment or of the one a build tool wraps in its own, as Gradle does for an
     * incremental annotation processor. None when javac's environment cannot be had.
     *
     * @param environment The processing environment
     * @return The trees, if any
     */
    static @Nullable Trees trees(ProcessingEnvironment environment) {
        ProcessingEnvironment candidate = environment;
        for (int i = 0; candidate != null && i < MAX_WRAPPERS; i++) {
            try {
                return Trees.instance(candidate);
            } catch (IllegalArgumentException e) {
                candidate = wrapped(candidate);
            }
        }
        return null;
    }

    /**
     * The processing environment a wrapper holds in a field, as Gradle's does.
     *
     * @param wrapper The wrapper
     * @return The environment it wraps, if any
     */
    static @Nullable ProcessingEnvironment wrapped(ProcessingEnvironment wrapper) {
        for (Class<?> type = wrapper.getClass(); type != Object.class; type = type.getSuperclass()) {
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
}
