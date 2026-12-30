// tag::imports[]
import { Singleton } from "java:jakarta.inject";
import { Valid } from "java:jakarta.validation";
import { Person } from "../Person";
// end::imports[]

// tag::class[]
@Singleton
export class PersonService {
    sayHello(@Valid person: Person): void {
        console.log(`Hello ${person.name}`);
    }
}
// end::class[]
