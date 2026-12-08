package io.micronaut.validation.reflection;

import io.micronaut.validation.validator.DefaultValidatorFactory;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class InheritedInterfaceReflectionTest {

    public interface Api {
        String value();

        void save(@NotNull String item);
    }

    public interface StrictApi extends Api {
        @Override
        @NotNull String value();
    }

    public static class Base implements Api {
        @Override
        public @Size(max = 1) String value() {
            return null;
        }

        @Override
        public void save(String item) {
        }
    }

    public static class Child extends Base implements StrictApi {
    }

    public interface DefaultedApi extends Api {
        @Override
        default @NotNull String value() {
            return null;
        }
    }

    public static class PrivateValue {
        private String value() {
            return "private";
        }
    }

    public abstract static class DefaultedChild extends PrivateValue implements DefaultedApi {
    }

    public static class DefaultedReceiver extends DefaultedChild {
        @Override
        public void save(String item) {
        }
    }

    public static class ProtectedBase {
        protected String value() {
            return null;
        }
    }

    public static class ProtectedChild extends ProtectedBase {
        @Override
        protected @NotNull String value() {
            return null;
        }
    }

    @Test
    void aConstraintOfAnInterfaceTheReceiverAddsApplies() throws Exception {
        try (var factory = new DefaultValidatorFactory()) {
            var executables = factory.getValidator().forExecutables();
            Child child = new Child();
            assertEquals(1, executables.validateReturnValue(child, Api.class.getMethod("value"), null).size());
            assertEquals(1, executables.validateReturnValue(child, Base.class.getMethod("value"), null).size());
            assertEquals(0, executables.validateReturnValue(new Base(), Api.class.getMethod("value"), null).size());
            // the constraints of the class the method is inherited from apply once
            assertEquals(1, executables.validateReturnValue(child, Api.class.getMethod("value"), "ab").size());
            assertEquals(1, executables.validateParameters(child, Api.class.getMethod("save", String.class), new Object[]{null}).size());
            assertEquals(1, executables.validateParameters(child, Base.class.getMethod("save", String.class), new Object[]{null}).size());
        }
    }

    @Test
    void aDefaultMethodTheReceiverInheritsKeepsItsConstraints() throws Exception {
        try (var factory = new DefaultValidatorFactory()) {
            var executables = factory.getValidator().forExecutables();
            assertEquals(1, executables.validateReturnValue(new DefaultedReceiver(), Api.class.getMethod("value"), null).size());
        }
    }

    @Test
    void aProtectedOverrideKeepsItsConstraints() throws Exception {
        try (var factory = new DefaultValidatorFactory()) {
            var executables = factory.getValidator().forExecutables();
            assertEquals(1, executables.validateReturnValue(new ProtectedChild(), ProtectedBase.class.getDeclaredMethod("value"), null).size());
            assertEquals(0, executables.validateReturnValue(new ProtectedBase(), ProtectedBase.class.getDeclaredMethod("value"), null).size());
        }
    }

    @Test
    void anOverrideThroughAWideningOverrideInAnotherPackageKeepsItsConstraints() throws Exception {
        // Child overrides the package-private Base.value() through Mid's protected override, JLS 8.4.8.1
        try (var factory = new DefaultValidatorFactory()) {
            var executables = factory.getValidator().forExecutables();
            var method = io.micronaut.validation.reflection.widening.base.Base.class.getDeclaredMethod("value");
            assertEquals(1, executables.validateReturnValue(new io.micronaut.validation.reflection.widening.child.Child(), method, null).size());
            assertEquals(0, executables.validateReturnValue(new io.micronaut.validation.reflection.widening.base.Mid(), method, null).size());
        }
    }

    @Test
    void aPackagePrivateMethodDoesNotImplementAnInterfaceMethod() throws Exception {
        // PackageBase.value() is package-private: the public ImplementingChild.value() implements ValueApi.value()
        try (var factory = new DefaultValidatorFactory()) {
            var executables = factory.getValidator().forExecutables();
            var method = io.micronaut.validation.reflection.widening.base.ValueApi.class.getMethod("value");
            assertEquals(1, executables.validateReturnValue(new io.micronaut.validation.reflection.widening.child.ImplementingChild(), method, null).size());
        }
    }

    @Test
    void theOverrideAReceiverRunsKeepsItsConstraintsBesideAnUnrelatedMethodOfTheSameSignature() throws Exception {
        // UnrelatedChild.value() overrides nothing: a call through PackageBase.value() runs ConstrainedMid.value()
        try (var factory = new DefaultValidatorFactory()) {
            var executables = factory.getValidator().forExecutables();
            var method = io.micronaut.validation.reflection.widening.base.PackageBase.class.getDeclaredMethod("value");
            assertEquals(1, executables.validateReturnValue(new io.micronaut.validation.reflection.widening.child.UnrelatedChild(), method, null).size());
        }
    }
}
