package io.micronaut.validation.reflection.widening.child;

import io.micronaut.validation.reflection.widening.base.ConstrainedMid;

public class UnrelatedChild extends ConstrainedMid {
    // overrides nothing: ConstrainedMid.value() is package-private in another package
    String value() {
        return "unrelated";
    }
}
