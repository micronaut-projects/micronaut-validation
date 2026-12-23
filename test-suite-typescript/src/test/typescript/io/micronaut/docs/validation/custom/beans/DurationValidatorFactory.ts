import { Factory } from "java:io.micronaut.context.annotation";
import { AnnotationValue } from "java:io.micronaut.core.annotation";
import { ConstraintValidator, ConstraintValidatorContext } from "java:io.micronaut.validation.validator.constraints";
import { Singleton } from "java:jakarta.inject";
import type { FactoryDuration } from "./Constraints";

export class FactoryDurationValidator implements ConstraintValidator.Required<typeof FactoryDuration, string> {

    isValid(value: string | null,
            annotationMetadata: AnnotationValue<typeof FactoryDuration>,
            context: ConstraintValidatorContext): boolean {
        context.messageTemplate("a factory refused {validatedValue}");
        return value == null || /^PT?\d+[SMHD]$/.test(value);
    }
}

@Factory
export class DurationValidatorFactory {

    @Singleton
    factoryDurationValidator(): ConstraintValidator.Required<typeof FactoryDuration, string> {
        return new FactoryDurationValidator();
    }
}
