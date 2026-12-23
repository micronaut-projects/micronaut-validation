import { MicronautTest } from "java:io.micronaut.test.extensions.junit5.annotation";
import { Inject } from "java:jakarta.inject";
import { ConstraintViolationException } from "java:jakarta.validation";
import { Assertions, Test } from "java:org.junit.jupiter.api";
import { DurationService } from "./DurationService";

/** A constraint with an empty `validatedBy` finds its validator among the beans, by the type arguments of the bean. */
@MicronautTest
export class ConstraintValidatorBeansSpec {
    @Inject
    private service!: DurationService;

    @Test
    testValidatorThatIsAClass(): void {
        Assertions.assertEquals("PT5M", this.service.byBean("PT5M"));

        const exception = Assertions.assertThrows(ConstraintViolationException, () => this.service.byBean("junk"));

        Assertions.assertEquals("byBean.duration: a bean refused junk", exception.getMessage());
    }

    @Test
    testValidatorThatAFactoryReturns(): void {
        Assertions.assertEquals("PT5M", this.service.byFactory("PT5M"));

        const exception = Assertions.assertThrows(ConstraintViolationException, () => this.service.byFactory("junk"));

        Assertions.assertEquals("byFactory.duration: a factory refused junk", exception.getMessage());
    }

    @Test
    testConstraintThatIsRepeated(): void {
        Assertions.assertEquals("PT5M", this.service.byRepeated("PT5M"));

        const exception = Assertions.assertThrows(ConstraintViolationException, () => this.service.byRepeated("junk"));

        const templates: string[] = [];
        for (const violation of exception.getConstraintViolations()) {
            templates.push(violation.getConstraintDescriptor().getMessageTemplate());
        }
        Assertions.assertEquals("another message, invalid duration ({validatedValue})", templates.sort().join(", "));
    }
}
