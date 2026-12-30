// tag::imports[]
import { MicronautTest } from "java:io.micronaut.test.extensions.junit5.annotation";
import { Validator } from "java:io.micronaut.validation.validator";
import { Inject } from "java:jakarta.inject";
import { ConstraintViolationException } from "java:jakarta.validation";
import { Assertions, Test } from "java:org.junit.jupiter.api";
import { Person } from "../Person";
import { PersonService } from "./PersonService";
// end::imports[]

@MicronautTest
export class PersonServiceSpec {

    // tag::validator[]
    @Inject
    private validator!: Validator;

    @Test
    testThatPersonIsValidWithValidator(): void {
        const person = new Person("", 10);

        const constraintViolations = this.validator.validate(person); // <1>

        Assertions.assertEquals(2, constraintViolations.size()); // <2>
    }
    // end::validator[]

    // tag::validate-service[]
    @Inject
    private personService!: PersonService;

    @Test
    testThatPersonIsValid(): void {
        const person = new Person("", 10);

        const exception = Assertions.assertThrows(ConstraintViolationException, () =>
            this.personService.sayHello(person) // <1>
        );

        Assertions.assertEquals(2, exception.getConstraintViolations().size()); // <2>
    }
    // end::validate-service[]
}
