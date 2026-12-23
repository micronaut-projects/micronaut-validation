// tag::imports[]
import { Factory } from "java:io.micronaut.context.annotation";
import { AnnotationValue } from "java:io.micronaut.core.annotation";
import { ConstraintValidator, ConstraintValidatorContext } from "java:io.micronaut.validation.validator.constraints";
import { Singleton } from "java:jakarta.inject";
import type { DurationPattern } from "./DurationPattern";
// end::imports[]

// tag::class[]
export class DurationValidator implements ConstraintValidator.Required<typeof DurationPattern, any> {

    isValid(value: any,
            annotationMetadata: AnnotationValue<typeof DurationPattern>,
            context: ConstraintValidatorContext): boolean {
        context.messageTemplate("invalid duration ({validatedValue}), additional custom message"); // <1>
        return value == null || /^PT?\d+[SMHD]$/.test(String(value));
    }
}

@Factory
export class MyValidatorFactory {

    @Singleton
    durationPatternValidator(): ConstraintValidator.Required<typeof DurationPattern, any> {
        return new DurationValidator();
    }
}
// end::class[]
