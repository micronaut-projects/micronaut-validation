// tag::imports[]
import { Retention, RetentionPolicy } from "java:java.lang.annotation";
import { annotation } from "micronaut";
import { DurationPattern } from "./DurationPattern";
// end::imports[]

// tag::class[]
@Retention(RetentionPolicy.RUNTIME)
class TimeOffMembers {
    @DurationPattern
    declare duration: string;
}
export const TimeOff = annotation(TimeOffMembers);
// end::class[]
