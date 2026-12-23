// tag::imports[]
import { AnnotationValue } from "java:io.micronaut.core.annotation";
import { ConstraintValidator, ConstraintValidatorContext } from "java:io.micronaut.validation.validator.constraints";
import { Singleton } from "java:jakarta.inject";
import { Duration } from "java:java.time";
import type { DurationPattern } from "./DurationPattern";
// end::imports[]

// tag::class[]
@Singleton
export class MyValidatorBean implements ConstraintValidator.Required<typeof DurationPattern, any> {

    isValid(value: any,
            annotationMetadata: AnnotationValue<typeof DurationPattern>,
            context: ConstraintValidatorContext): boolean {
        context.messageTemplate("invalid duration ({validatedValue}), additional custom message"); // <1>
        if (value == null) {
            return true;
        }
        try {
            Duration.parse(String(value));
            return true;
        } catch {
            return false;
        }
    }
}
// end::class[]
