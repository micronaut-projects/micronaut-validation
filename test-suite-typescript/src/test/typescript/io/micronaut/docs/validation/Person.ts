// tag::class[]
import { Introspected } from "java:io.micronaut.core.annotation";
import { Min, NotBlank } from "java:jakarta.validation.constraints";
import type { int } from "micronaut";

@Introspected
export class Person {
    constructor(
        @NotBlank public name: string,
        @Min(18) public age: int
    ) {
    }
}
// end::class[]
