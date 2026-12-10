package io.micronaut.validation.reflection;

/**
 * Method hierarchies declaring cross-parameter constraints, described by reflection only.
 */
public final class CrossParameterHierarchy {

    private CrossParameterHierarchy() {
    }

    /**
     * Declares the method unconstrained.
     */
    public static class Base {
        public void call(String a) {
        }
    }

    /**
     * Adds a cross-parameter constraint, which an overriding method cannot.
     */
    public static class Middle extends Base {
        @Override
        @Flag
        public void call(String a) {
        }
    }

    /**
     * Redeclares the method unconstrained.
     */
    public static class Leaf extends Middle {
        @Override
        public void call(String a) {
        }
    }

    /**
     * Declares a cross-parameter constraint at the root of the hierarchy.
     */
    public interface Api {
        @Flag
        void call(String a);
    }

    /**
     * Inherits the constraint of the interface.
     */
    public static class Implementation implements Api {
        @Override
        public void call(String a) {
        }
    }

    /**
     * Returns a value.
     */
    public interface Source {
        String value();
    }

    /**
     * Adds a constraint of the return value: with no parameters, the constraint applies to the return value.
     */
    public static class ConstrainedSource implements Source {
        @Override
        @DualTarget
        public String value() {
            return "v";
        }
    }

    /**
     * Declares a constraint with both targets where neither applies.
     */
    public static class Reset {
        @DualTarget
        public void reset() {
        }
    }

    /**
     * Declares the method that the middle class constrains.
     */
    public interface ParameterApi {
        void call(String a);
    }

    /**
     * Adds a parameter constraint to the method of the interface, which an implementing method cannot.
     */
    public static class ParameterMiddle implements ParameterApi {
        @Override
        public void call(@jakarta.validation.constraints.NotNull String a) {
        }
    }

    /**
     * Redeclares the method unconstrained.
     */
    public static class ParameterLeaf extends ParameterMiddle {
        @Override
        public void call(String a) {
        }
    }
}
