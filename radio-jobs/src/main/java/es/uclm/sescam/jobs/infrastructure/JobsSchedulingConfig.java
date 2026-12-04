package es.uclm.sescam.jobs.infrastructure;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Switches on the timers of {@code radio-jobs} ({@code @Scheduled}). It lives in this module and not in
 * {@code RadioApplication}, so the application class does not change.
 *
 * <p>{@code radio.jobs.enabled=false} switches every timer off (for example in a test that must control when the
 * reminders are sent); without the property they are on.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(name = "radio.jobs.enabled", havingValue = "true", matchIfMissing = true)
public class JobsSchedulingConfig {
}
