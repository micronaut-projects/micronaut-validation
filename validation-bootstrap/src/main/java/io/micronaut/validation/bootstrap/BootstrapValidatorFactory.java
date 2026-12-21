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
package io.micronaut.validation.bootstrap;

import io.micronaut.context.ApplicationContext;
import io.micronaut.validation.validator.DefaultValidatorFactory;
import io.micronaut.validation.validator.Validator;
import io.micronaut.validation.validator.ValidatorConfiguration;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Validator factory backed by a private bootstrap {@link ApplicationContext}.
 *
 * @since 5.3.0
 */
final class BootstrapValidatorFactory extends DefaultValidatorFactory {

    private final ApplicationContext applicationContext;
    private final AtomicBoolean shuttingDown = new AtomicBoolean();

    BootstrapValidatorFactory(Validator validator,
                              ValidatorConfiguration configuration,
                              ApplicationContext applicationContext) {
        super(validator, configuration);
        this.applicationContext = applicationContext;
    }

    @Override
    protected jakarta.validation.Validator newValidator(ValidatorConfiguration configuration) {
        return MicronautValidatorConfiguration.createValidator(configuration);
    }

    /** The application context running while the factory is open. */
    ApplicationContext applicationContext() {
        return applicationContext;
    }

    @Override
    public void close() {
        if (!shuttingDown.compareAndSet(false, true)) {
            // another caller shuts the factory down: only it enters the shutdown of the factory, and it closes the
            // context once the validations it waits for end
            return;
        }
        try {
            super.close();
        } finally {
            applicationContext.close();
        }
    }
}
