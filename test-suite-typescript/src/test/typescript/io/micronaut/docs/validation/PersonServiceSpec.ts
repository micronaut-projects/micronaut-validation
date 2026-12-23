// tag::imports[]
import { MicronautTest } from "java:io.micronaut.test.extensions.junit5.annotation";
import { ConstraintViolationException } from "java:jakarta.validation";
import { Assertions, Test } from "java:org.junit.jupiter.api";
import { PersonService } from "./PersonService";
// end::imports[]

// tag::test[]
@MicronautTest
export class PersonServiceSpec {

    constructor(private readonly personService: PersonService) {
    }

    @Test
    testThatNameIsValidated(): void {
        const exception = Assertions.assertThrows(ConstraintViolationException, () =>
            this.personService.sayHello("") // <1>
        );

        Assertions.assertEquals("sayHello.name: must not be blank", exception.getMessage()); // <2>
    }
}
// end::test[]
