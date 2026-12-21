package io.micronaut.validation.reflection.widening.base;

import jakarta.validation.constraints.NotNull;

public class ConstrainedMid extends PackageBase {
    @Override
    @NotNull String value() {
        return null;
    }
}
