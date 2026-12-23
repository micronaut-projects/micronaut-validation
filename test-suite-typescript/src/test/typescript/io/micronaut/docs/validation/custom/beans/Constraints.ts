import { Constraint } from "java:jakarta.validation";
import { annotation } from "micronaut";

@Constraint({ validatedBy: [] })
class BeanDurationMembers {
    message?: string = "invalid duration ({validatedValue})";
}
/** A constraint whose validator is a bean that is a class. */
export const BeanDuration = annotation(BeanDurationMembers);

@Constraint({ validatedBy: [] })
class FactoryDurationMembers {
    message?: string = "invalid duration ({validatedValue})";
}
/** A constraint whose validator a factory returns. */
export const FactoryDuration = annotation(FactoryDurationMembers);
