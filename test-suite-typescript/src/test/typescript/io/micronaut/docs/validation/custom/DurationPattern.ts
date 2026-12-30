// tag::imports[]
import { Constraint } from "java:jakarta.validation";
import { Repeatable, Retention, RetentionPolicy } from "java:java.lang.annotation";
import { annotation } from "micronaut";
import { MyValidatorBean } from "./MyValidatorBean";
// end::imports[]

// tag::class[]
class DurationPatternListMembers {
    declare value: (typeof DurationPattern)[]; // <3>
}
export const DurationPatternList = annotation(DurationPatternListMembers);

@Retention(RetentionPolicy.RUNTIME)
@Constraint({ validatedBy: MyValidatorBean }) // <1>
@Repeatable(DurationPatternList)
class DurationPatternMembers {
    message?: string = "invalid duration ({validatedValue})"; // <2>
}
export const DurationPattern = annotation(DurationPatternMembers);
// end::class[]
