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

import io.micronaut.core.annotation.Introspected;
import jakarta.validation.MessageInterpolator;
import jakarta.validation.constraints.NotNull;
import org.junit.jupiter.api.Test;

import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BootstrapValidatorFactoryCloseTest {

    @Test
    void aSecondCloseLeavesTheContextToTheCallerShuttingTheFactoryDown() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var configuration = new MicronautValidatorConfiguration();
        configuration.ignoreXmlConfiguration();
        configuration.messageInterpolator(new MessageInterpolator() {
            @Override
            public String interpolate(String messageTemplate, Context context) {
                entered.countDown();
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return messageTemplate;
            }

            @Override
            public String interpolate(String messageTemplate, Context context, Locale locale) {
                return interpolate(messageTemplate, context);
            }
        });
        var factory = (BootstrapValidatorFactory) configuration.buildValidatorFactory();
        var validator = factory.getValidator();
        Thread validation = new Thread(() -> validator.validate(new Bean()));
        validation.start();
        assertTrue(entered.await(10, TimeUnit.SECONDS));
        Thread first = new Thread(factory::close);
        first.start();
        // the first close marks the factory closed and waits for the running validation
        Thread.sleep(200);

        factory.close();
        assertTrue(factory.applicationContext().isRunning(), "the context outlives the validation the first close waits for");

        release.countDown();
        validation.join(10_000);
        first.join(10_000);
        assertFalse(factory.applicationContext().isRunning());
    }

    @Introspected
    public static class Bean {
        @NotNull
        public String getValue() {
            return null;
        }
    }
}
