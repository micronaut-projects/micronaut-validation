package io.micronaut.validation.reflection.widening.child;

import io.micronaut.validation.reflection.widening.base.PackageBase;
import io.micronaut.validation.reflection.widening.base.ValueApi;
import jakarta.validation.constraints.NotNull;

public class ImplementingChild extends PackageBase implements ValueApi {
    @Override
    public @NotNull String value() {
        return null;
    }
}
