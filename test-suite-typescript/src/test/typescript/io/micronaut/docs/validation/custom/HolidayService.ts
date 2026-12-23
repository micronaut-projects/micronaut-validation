import { Executable } from "java:io.micronaut.context.annotation";
import { Singleton } from "java:jakarta.inject";
import { NotBlank } from "java:jakarta.validation.constraints";
import { Duration } from "java:java.time";
import { DurationPattern } from "./DurationPattern";

// tag::class[]
@Singleton
export class HolidayService {

    // tag::method[]
    @Executable
    startHoliday(@NotBlank person: string,
                 @DurationPattern duration: string): string {
        const d = Duration.parse(duration);
        return `Person ${person} is off on holiday for ${d.toMinutes()} minutes`;
    }
    // end::method[]

    startHolidayBetween(@DurationPattern fromDuration: string,
                        @DurationPattern toDuration: string,
                        @NotBlank person: string): string {
        const d = Duration.parse(fromDuration);
        const e = Duration.parse(toDuration);
        return `Person ${person} is off on holiday from ${d} to ${e}`;
    }
}
// end::class[]
