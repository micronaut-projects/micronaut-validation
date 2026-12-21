package io.micronaut.validation.reflection.widening.child;

import io.micronaut.validation.reflection.widening.base.Mid;
import jakarta.validation.constraints.NotNull;

public class Child extends Mid {
    @Override
    protected @NotNull String value() {
        return null;
    }
}
