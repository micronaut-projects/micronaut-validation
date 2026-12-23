import { Singleton } from "java:jakarta.inject";
import { DurationPattern } from "../DurationPattern";
import { BeanDuration, FactoryDuration } from "./Constraints";

@Singleton
export class DurationService {

    byBean(@BeanDuration duration: string): string {
        return duration;
    }

    byFactory(@FactoryDuration duration: string): string {
        return duration;
    }

    byRepeated(@DurationPattern @DurationPattern({ message: "another message" }) duration: string): string {
        return duration;
    }
}
