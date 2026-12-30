// tag::imports[]
import { Singleton } from "java:jakarta.inject";
import { NotBlank } from "java:jakarta.validation.constraints";
// end::imports[]

// tag::class[]
@Singleton
export class PersonService {
    sayHello(@NotBlank name: string): void {
        console.log(`Hello ${name}`);
    }
}
// end::class[]
