import { AnnotationValue } from "java:io.micronaut.core.annotation";
import { ConstraintValidator, ConstraintValidatorContext } from "java:io.micronaut.validation.validator.constraints";
import { Singleton } from "java:jakarta.inject";
import type { BeanDuration } from "./Constraints";

@Singleton
export class BeanDurationValidator implements ConstraintValidator.Required<typeof BeanDuration, string> {

    isValid(value: string | null,
            annotationMetadata: AnnotationValue<typeof BeanDuration>,
            context: ConstraintValidatorContext): boolean {
        context.messageTemplate("a bean refused {validatedValue}");
        return value == null || /^PT?\d+[SMHD]$/.test(value);
    }
}
