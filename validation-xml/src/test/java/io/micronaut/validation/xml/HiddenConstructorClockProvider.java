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
package io.micronaut.validation.xml;

import jakarta.validation.ClockProvider;

import java.time.Clock;

/**
 * A clock provider validation.xml cannot name: it has no public no-argument constructor.
 */
public final class HiddenConstructorClockProvider implements ClockProvider {

    private HiddenConstructorClockProvider() {
    }

    @Override
    public Clock getClock() {
        return Clock.systemUTC();
    }
}
