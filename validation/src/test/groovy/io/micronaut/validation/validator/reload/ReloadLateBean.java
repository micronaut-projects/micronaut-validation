package io.micronaut.validation.validator.reload;

import io.micronaut.context.annotation.Requires;
import jakarta.inject.Singleton;

/**
 * A bean enabled by one registered while the application runs.
 */
@Singleton
@Requires(beans = ReloadLateDependency.class)
public class ReloadLateBean {
}
