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
package io.micronaut.validation;

import io.micronaut.context.ApplicationContext;
import io.micronaut.context.annotation.Factory;
import io.micronaut.context.annotation.Replaces;
import io.micronaut.context.annotation.Requires;
import jakarta.inject.Singleton;
import jakarta.validation.ConstraintDeclarationException;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import jakarta.validation.constraints.NotNull;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * A method left out of executable validation runs without its description being looked up: an invalid
 * description, which the lookup reports, does not stop it.
 */
class DisabledValidationDescriptorLookupTest {

    static final String SPEC = "DisabledValidationDescriptorLookupTest";
    static final AtomicInteger LOOKUPS = new AtomicInteger();

    @Test
    void theDescriptionIsNotLookedUpWithExecutableValidationDisabled() {
        LOOKUPS.set(0);
        try (ApplicationContext context = ApplicationContext.run(Map.of(
            "spec.name", SPEC,
            "micronaut.validator.executable-validation-enabled", "false"))) {
            Service service = context.getBean(Service.class);
            assertEquals("ran", service.run(null));
            assertEquals(0, LOOKUPS.get());
        }
    }

    @Test
    void theDescriptionIsLookedUpWithExecutableValidationEnabled() {
        // the same lookup is reached when the method is validated: the test above proves the guard
        LOOKUPS.set(0);
        try (ApplicationContext context = ApplicationContext.run(Map.of("spec.name", SPEC))) {
            Service service = context.getBean(Service.class);
            assertThrows(ConstraintDeclarationException.class, () -> service.run("value"));
            assertEquals(1, LOOKUPS.get());
        }
    }

    @Singleton
    @Requires(property = "spec.name", value = SPEC)
    public static class Service {
        public String run(@NotNull String value) {
            return "ran";
        }
    }

    @Factory
    @Requires(property = "spec.name", value = SPEC)
    static class FailingDescriptions {

        @Singleton
        @Replaces(ValidatorFactory.class)
        ValidatorFactory validatorFactory() {
            Validator validator = (Validator) Proxy.newProxyInstance(Validator.class.getClassLoader(), new Class<?>[]{Validator.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getConstraintsForClass" -> {
                        LOOKUPS.incrementAndGet();
                        throw new ConstraintDeclarationException("invalid description");
                    }
                    case "forExecutables" -> Proxy.newProxyInstance(Validator.class.getClassLoader(),
                        new Class<?>[]{jakarta.validation.executable.ExecutableValidator.class},
                        (p, m, a) -> m.getName().startsWith("validate") ? java.util.Set.of() : null);
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    case "toString" -> "FailingDescriptions";
                    default -> throw new UnsupportedOperationException(method.getName());
                });
            return (ValidatorFactory) Proxy.newProxyInstance(ValidatorFactory.class.getClassLoader(), new Class<?>[]{ValidatorFactory.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getValidator" -> validator;
                    case "close" -> null;
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    case "toString" -> "FailingDescriptions";
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        }
    }
}
