/*
 * Copyright 2017-2023 original authors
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

import io.micronaut.core.annotation.Internal;
import org.jspecify.annotations.Nullable;
import io.micronaut.core.type.Argument;
import io.micronaut.core.type.ReturnType;
import io.micronaut.inject.MethodReference;
import jakarta.validation.ConstraintTarget;
import jakarta.validation.ElementKind;
import jakarta.validation.Path;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Path implementation.
 *
 * @author Denis Stepanov
 * @since 4.0.0
 */
// opportunistically extend ArrayList
@Internal
final class ValidationPath extends ArrayList<Path.Node> implements Path {

    private ContainerContext containerContext = DefaultContainerContext.NONE;

    private final ContextualPath popPath = new ContextualPath() {
        @Override
        public void close() {
            removeLast();
        }
    };

    /**
     * Copy constructor.
     *
     * @param nodes The nodes
     */
    ValidationPath(ValidationPath nodes) {
        super(nodes.size());
        addAll(nodes);
    }

    ValidationPath() {
    }

    @Override
    public Node removeLast() {
        return remove(size() - 1);
    }

    @Nullable Node peekLast() {
        return isEmpty() ? null : get(size() - 1);
    }

    @Override
    public String toString() {
        // the format of the reference implementation: a node in a container appends the type parameter of a
        // container with several ones and its index or key to the text before it, then its name follows a dot
        StringBuilder builder = new StringBuilder();
        final Iterator<Node> i = iterator();
        while (i.hasNext()) {
            final Node node = i.next();
            if (node.getKind() == ElementKind.BEAN && i.hasNext() && !node.isInIterable()) {
                // a bean node in a container still prints its index or key, a bean node added after it nothing
                continue;
            }
            if (node.isInIterable()) {
                appendTypeParameter(builder, node);
                builder.append('[');
                if (node.getIndex() != null) {
                    builder.append(node.getIndex());
                } else if (node.getKey() != null) {
                    builder.append(node.getKey());
                }
                builder.append(']');
            }
            String name = node.getName();
            if (name != null && !name.isEmpty()) {
                if (!builder.isEmpty()) {
                    builder.append('.');
                }
                builder.append(name);
            }
        }
        return builder.toString();
    }

    private static void appendTypeParameter(StringBuilder builder, Node node) {
        Class<?> containerClass;
        Integer typeArgumentIndex;
        if (node.getKind() == ElementKind.CONTAINER_ELEMENT) {
            Path.ContainerElementNode element = node.as(Path.ContainerElementNode.class);
            containerClass = element.getContainerClass();
            typeArgumentIndex = element.getTypeArgumentIndex();
        } else if (node.getKind() == ElementKind.PROPERTY) {
            Path.PropertyNode property = node.as(Path.PropertyNode.class);
            containerClass = property.getContainerClass();
            typeArgumentIndex = property.getTypeArgumentIndex();
        } else if (node.getKind() == ElementKind.BEAN) {
            Path.BeanNode bean = node.as(Path.BeanNode.class);
            containerClass = bean.getContainerClass();
            typeArgumentIndex = bean.getTypeArgumentIndex();
        } else {
            return;
        }
        // the reference implementation names the type parameter of a container with several ones but the value of
        // a map; without reflection on generic signatures only the key of a map, K, is named
        if (containerClass != null && typeArgumentIndex != null && typeArgumentIndex == 0 && Map.class.isAssignableFrom(containerClass)) {
            builder.append("<K>");
        }
    }

    ContextualPath withContainerContext(ContainerContext containerContext) {
        ContainerContext prevContainerContext = this.containerContext;
        this.containerContext = containerContext;
        return () -> this.containerContext = prevContainerContext;
    }

    ContextualPath addBeanNode() {
        return addBeanNode(containerContext);
    }

    ContextualPath addBeanNode(ContainerContext containerContext) {
        return addNode(new ValidationPath.DefaultBeanNode(containerContext));
    }

    ContextualPath addPropertyNode(String name) {
        return addPropertyNode(name, containerContext);
    }

    ContextualPath addPropertyNode(String name, ContainerContext containerContext) {
        return addNode(new ValidationPath.DefaultPropertyNode(name, containerContext));
    }

    ContextualPath addParameterNode(@Nullable String name, int index) {
        return addNode(new ValidationPath.DefaultParameterNode(name, index));
    }

    ContextualPath addCrossParameterNode() {
        return addNode(new ValidationPath.DefaultCrossParameterNode());
    }

    ContextualPath addReturnValueNode() {
        return addNode(new ValidationPath.DefaultReturnValueNode());
    }

    ContextualPath addContainerElementNode(String name, ContainerContext containerContext) {
        return addNode(new ValidationPath.DefaultContainerElementNode(name, containerContext));
    }

    ContextualPath addMethodNode(MethodReference<?, ?> reference) {
        return addNode(new ValidationPath.DefaultMethodNode(reference));
    }

    private ContextualPath addNode(Node node) {
        add(node);
        ContextualPath contextualPath = withContainerContext(DefaultContainerContext.NONE);

        return () -> {
            popPath.close();
            contextualPath.close();
        };
    }

    /**
     * @param type A type
     * @return The name of the type without its package and enclosing types, the name of its constructor nodes
     */
    static String simpleName(Class<?> type) {
        String name = type.getName();
        int start = Math.max(name.lastIndexOf('.'), name.lastIndexOf('$')) + 1;
        // a local class, Outer$1Local, is named without the index the compiler puts before its name, as
        // Class#getSimpleName names it; an anonymous one has no name
        if (start > 0 && name.charAt(start - 1) == '$') {
            while (start < name.length() && Character.isDigit(name.charAt(start))) {
                start++;
            }
        }
        return name.substring(start);
    }

    @SuppressWarnings("unchecked")
    ContextualPath addConstructorNode(String simpleName, Class<?> declaringType, Argument<?>... constructorArguments) {
        final ValidationPath.DefaultConstructorNode node = new ValidationPath.DefaultConstructorNode(new MethodReference<>() {

            @Override
            public Argument[] getArguments() {
                return constructorArguments;
            }

            @Override
            public Method getTargetMethod() {
                // a constructor is no method: the parameter names of a constructor node are read from its Constructor
                throw new UnsupportedOperationException("A constructor of " + declaringType.getName() + " has no target method");
            }

            @Override
            public ReturnType<Object> getReturnType() {
                // a constructor returns the object it creates
                return ReturnType.of((Class<Object>) declaringType);
            }

            @Override
            public Class getDeclaringType() {
                return declaringType;
            }

            @Override
            public String getMethodName() {
                return simpleName;
            }
        });
        add(node);
        return popPath;
    }

    public ContextualPath cascaded() {
        Node last = peekLast();
        if (containerContext.containerClass() == null && last != null && last.getKind() == ElementKind.CONTAINER_ELEMENT) {
            DefaultContainerElementNode removed = (DefaultContainerElementNode) removeLast();
            ContainerContext prevContainerContext = containerContext;
            containerContext = removed.containerContext;
            return () -> {
                add(removed);
                containerContext = prevContainerContext;
            };
        }
        return () -> {
        };
    }

    public @Nullable Node last() {
        return peekLast();
    }

    public ValidationPath previousPath() {
        ValidationPath path = new ValidationPath(this);
        path.removeLast();
        if (path.isEmpty()) {
            path.add(new DefaultBeanNode(containerContext));
        }
        return path;
    }

    public ConstraintTarget getConstraintTarget() {
        DefaultNode node = (DefaultNode) peekLast();
        return node == null ? ConstraintTarget.IMPLICIT : node.getConstraintTarget();
    }

    /**
     * Default Return value node implementation.
     */
    static final class DefaultReturnValueNode extends DefaultNode implements ReturnValueNode {

        public DefaultReturnValueNode() {
            super("<return value>", DefaultContainerContext.NONE);
        }

        @Override
        public ElementKind getKind() {
            return ElementKind.RETURN_VALUE;
        }

        @Override
        public ConstraintTarget getConstraintTarget() {
            return ConstraintTarget.RETURN_VALUE;
        }
    }

    /**
     * Default bean node implementation.
     */
    static final class DefaultBeanNode extends DefaultNode implements BeanNode {
        public DefaultBeanNode(ContainerContext containerContext) {
            super(null, containerContext);
        }

        @Override
        public @Nullable Class<?> getContainerClass() {
            return containerContext.containerClass();
        }

        @Override
        public @Nullable Integer getTypeArgumentIndex() {
            return containerContext.typeArgumentIndex();
        }

        @Override
        public ElementKind getKind() {
            return ElementKind.BEAN;
        }
    }

    /**
     * Default property node implementation.
     */
    static final class DefaultPropertyNode extends DefaultNode implements PropertyNode {
        public DefaultPropertyNode(String name, ContainerContext containerContext) {
            super(name, containerContext);
        }

        @Override
        public @Nullable Class<?> getContainerClass() {
            return containerContext.containerClass();
        }

        @Override
        public @Nullable Integer getTypeArgumentIndex() {
            return containerContext.typeArgumentIndex();
        }

        @Override
        public ElementKind getKind() {
            return ElementKind.PROPERTY;
        }
    }

    /**
     * Default parameter node implementation.
     */
    static final class DefaultParameterNode extends DefaultNode implements ParameterNode {
        private final int parameterIndex;

        public DefaultParameterNode(@Nullable String name, int parameterIndex) {
            super(name, DefaultContainerContext.NONE);
            this.parameterIndex = parameterIndex;
        }

        @Override
        public ElementKind getKind() {
            return ElementKind.PARAMETER;
        }

        @Override
        public int getParameterIndex() {
            return parameterIndex;
        }
    }

    /**
     * Default cross parameter node implementation.
     */
    private static final class DefaultCrossParameterNode extends DefaultNode implements CrossParameterNode {

        public DefaultCrossParameterNode() {
            super("<cross-parameter>", DefaultContainerContext.NONE);
        }

        @Override
        public ElementKind getKind() {
            return ElementKind.CROSS_PARAMETER;
        }

        @Override
        public ConstraintTarget getConstraintTarget() {
            return ConstraintTarget.PARAMETERS;
        }
    }

    /**
     * Default node implementation.
     */
    abstract static class DefaultNode implements Node {
        protected final @Nullable String name;
        protected final ContainerContext containerContext;

        public DefaultNode(@Nullable String name, ContainerContext containerContext) {
            this.name = name;
            this.containerContext = containerContext;
        }

        @Override
        public @Nullable String getName() {
            return name;
        }

        @Override
        public boolean isInIterable() {
            return containerContext.isInIterable();
        }

        @Override
        public @Nullable Integer getIndex() {
            return containerContext.index();
        }

        @Override
        public @Nullable Object getKey() {
            return containerContext.key();
        }

        @Override
        public String toString() {
            // a bean node has no name
            return name == null ? "" : name;
        }

        @Override
        public <T extends Node> T as(Class<T> nodeType) {
            if (nodeType.isInstance(this)) {
                return nodeType.cast(this);
            }
            throw new ClassCastException("Unexpected type: " + nodeType);
        }

        public ConstraintTarget getConstraintTarget() {
            return ConstraintTarget.IMPLICIT;
        }

        /**
         * Nodes are values, as in the reference implementation: two violations of one constraint on the same
         * element, reported by two steps of a validation, are the same violation.
         */
        @Override
        public boolean equals(@Nullable Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof DefaultNode that) || getKind() != that.getKind()) {
                return false;
            }
            return Objects.equals(name, that.name)
                && isInIterable() == that.isInIterable()
                && Objects.equals(getIndex(), that.getIndex())
                && Objects.equals(getKey(), that.getKey())
                && Objects.equals(containerClass(this), containerClass(that))
                && Objects.equals(typeArgumentIndex(this), typeArgumentIndex(that))
                && parameterIndex(this) == parameterIndex(that)
                && Objects.equals(parameterTypes(this), parameterTypes(that));
        }

        @Override
        public int hashCode() {
            return Objects.hash(getKind(), name, getIndex(), getKey());
        }

        private static @Nullable Class<?> containerClass(Node node) {
            if (node instanceof ContainerElementNode n) {
                return n.getContainerClass();
            }
            if (node instanceof PropertyNode n) {
                return n.getContainerClass();
            }
            if (node instanceof BeanNode n) {
                return n.getContainerClass();
            }
            return null;
        }

        private static @Nullable Integer typeArgumentIndex(Node node) {
            if (node instanceof ContainerElementNode n) {
                return n.getTypeArgumentIndex();
            }
            if (node instanceof PropertyNode n) {
                return n.getTypeArgumentIndex();
            }
            if (node instanceof BeanNode n) {
                return n.getTypeArgumentIndex();
            }
            return null;
        }

        private static int parameterIndex(Node node) {
            return node instanceof ParameterNode n ? n.getParameterIndex() : -1;
        }

        private static @Nullable List<Class<?>> parameterTypes(Node node) {
            if (node instanceof MethodNode n) {
                return n.getParameterTypes();
            }
            if (node instanceof ConstructorNode n) {
                return n.getParameterTypes();
            }
            return null;
        }
    }

    /**
     * Method node implementation.
     */
    static class DefaultMethodNode extends DefaultNode implements MethodNode {

        private final MethodReference<?, ?> methodReference;

        public DefaultMethodNode(MethodReference<?, ?> methodReference) {
            super(methodReference.getMethodName(), DefaultContainerContext.NONE);
            this.methodReference = methodReference;
        }

        public MethodReference<?, ?> getMethodReference() {
            return methodReference;
        }

        @Override
        public List<Class<?>> getParameterTypes() {
            return Arrays.asList(methodReference.getArgumentTypes());
        }

        @Override
        public ElementKind getKind() {
            return ElementKind.METHOD;
        }

    }

    /**
     * Default container element node implementation.
     */
    private static final class DefaultContainerElementNode extends DefaultNode implements ContainerElementNode {

        public DefaultContainerElementNode(@Nullable String name, ContainerContext containerContext) {
            super(name, containerContext);
        }

        @Override
        public @Nullable Class<?> getContainerClass() {
            return containerContext.containerClass();
        }

        @Override
        public @Nullable Integer getTypeArgumentIndex() {
            return containerContext.typeArgumentIndex();
        }

        @Override
        public boolean isInIterable() {
            return containerContext.isInIterable();
        }

        @Override
        public @Nullable Integer getIndex() {
            return containerContext.index();
        }

        @Override
        public @Nullable Object getKey() {
            return containerContext.key();
        }

        @Override
        public ElementKind getKind() {
            return ElementKind.CONTAINER_ELEMENT;
        }

    }

    /**
     * Default constructor node.
     */
    static final class DefaultConstructorNode extends DefaultMethodNode implements ConstructorNode {
        public DefaultConstructorNode(MethodReference<Object, Object> methodReference) {
            super(methodReference);
        }

        @Override
        public ElementKind getKind() {
            return ElementKind.CONSTRUCTOR;
        }
    }

    public interface ContainerContext {
        static ContainerContext indexed(Class<?> containerClass, int index, @Nullable Integer typeArgumentIndex) {
            return new ValidationPath.DefaultContainerContext(containerClass, index, null, true, typeArgumentIndex);
        }

        static ContainerContext keyed(Class<?> containerClass, @Nullable Object key, @Nullable Integer typeArgumentIndex) {
            return new ValidationPath.DefaultContainerContext(containerClass, null, key, true, typeArgumentIndex);
        }

        static ContainerContext iterable(Class<?> containerClass, @Nullable Integer typeArgumentIndex) {
            return new ValidationPath.DefaultContainerContext(containerClass, null, null, true, typeArgumentIndex);
        }

        static ContainerContext value(Class<?> containerClass, @Nullable Integer typeArgumentIndex) {
            return new ValidationPath.DefaultContainerContext(containerClass, null, null, false, typeArgumentIndex);
        }

        @Nullable Class<?> containerClass();

        @Nullable Integer index();

        @Nullable Object key();

        boolean isInIterable();

        @Nullable Integer typeArgumentIndex();
    }

    /**
     * The container context.
     *
     * @param containerClass    The container class
     * @param index             The index
     * @param key               The key
     * @param isInIterable      Is iterable
     * @param typeArgumentIndex The type argument index
     */
    @Internal
    public record DefaultContainerContext(@Nullable Class<?> containerClass,
                                          @Nullable Integer index,
                                          @Nullable Object key,
                                          boolean isInIterable,
                                          @Nullable Integer typeArgumentIndex) implements ContainerContext {

        /**
         * Not in a container context.
         */
        @SuppressWarnings("StaticVariableName")
        static final DefaultContainerContext NONE = new DefaultContainerContext(null, null, null, false, null);

        /**
         * The iterable container context.
         *
         * @param containerClass The container class
         * @return new context
         */
        public static DefaultContainerContext ofIterableContainer(Class<?> containerClass) {
            return new DefaultContainerContext(containerClass, null, null, true, 0);
        }

        public static DefaultContainerContext ofContainer(Class<?> containerClass) {
            return new DefaultContainerContext(containerClass, null, null, false, 0);
        }

    }

    /**
     * The mutable container context.
     *
     */
    @Internal
    public static class MutableContainerContext implements ContainerContext {

        private @Nullable Class<?> containerClass;
        private @Nullable Integer index;
        private  @Nullable Object key;
        private  boolean isInIterable;
        private  @Nullable Integer typeArgumentIndex;

        public MutableContainerContext() {
        }

        public MutableContainerContext(ValidationPath.ContainerContext containerContext) {
            containerClass = containerContext.containerClass();
            index = containerContext.index();
            key = containerContext.key();
            isInIterable = containerContext.isInIterable();
            typeArgumentIndex = containerContext.typeArgumentIndex();
        }

        @Override
        public @Nullable Class<?> containerClass() {
            return containerClass;
        }

        @Override
        public @Nullable Integer index() {
            return index;
        }

        @Override
        public @Nullable Object key() {
            return key;
        }

        @Override
        public boolean isInIterable() {
            return isInIterable;
        }

        @Override
        public @Nullable Integer typeArgumentIndex() {
            return typeArgumentIndex;
        }

        public void inIterable() {
            isInIterable = true;
        }

        public void inContainer(Class<?> containerClass, Integer typeArgumentIndex) {
            this.containerClass = containerClass;
            this.typeArgumentIndex = typeArgumentIndex;
        }

        public void atKey(Object key) {
            this.key = key;
        }

        public void atIndex(Integer index) {
            this.index = index;
        }
    }

    @Internal
    public interface ContextualPath extends AutoCloseable {
        @Override
        void close();
    }
}
