import { MicronautTest } from "java:io.micronaut.test.extensions.junit5.annotation";
import { Inject } from "java:jakarta.inject";
import { ConstraintViolationException } from "java:jakarta.validation";
import { Assertions, Test } from "java:org.junit.jupiter.api";
import { HolidayService } from "./HolidayService";

@MicronautTest
export class DurationPatternValidatorSpec {

    // tag::test[]
    @Inject
    private holidayService!: HolidayService;

    @Test
    testCustomValidator(): void {
        const exception = Assertions.assertThrows(ConstraintViolationException, () =>
            this.holidayService.startHoliday("Fred", "junk") // <1>
        );

        Assertions.assertEquals("startHoliday.duration: invalid duration (junk), additional custom message", exception.getMessage()); // <2>
    }

    @Test
    testCustomAndDefaultValidator(): void {
        const exception = Assertions.assertThrows(ConstraintViolationException, () =>
            this.holidayService.startHolidayBetween("fromDurationJunk", "toDurationJunk", "")
        );

        const messages = new Map<string, string>();
        for (const violation of exception.getConstraintViolations()) {
            messages.set(violation.getPropertyPath().toString(), violation.getMessage());
        }

        Assertions.assertEquals("must not be blank", messages.get("startHolidayBetween.person"));
        Assertions.assertEquals("invalid duration (fromDurationJunk), additional custom message", messages.get("startHolidayBetween.fromDuration"));
        Assertions.assertEquals("invalid duration (toDurationJunk), additional custom message", messages.get("startHolidayBetween.toDuration"));
    }
    // end::test[]

    @Test
    testDurationThatHasSeveralUnits(): void {
        Assertions.assertEquals("Person Fred is off on holiday for 90 minutes", this.holidayService.startHoliday("Fred", "PT1H30M"));
    }

    @Test
    testDurationThatCannotBeParsed(): void {
        const exception = Assertions.assertThrows(ConstraintViolationException, () =>
            this.holidayService.startHoliday("Fred", "P1H")
        );

        Assertions.assertEquals("startHoliday.duration: invalid duration (P1H), additional custom message", exception.getMessage());
    }
}
