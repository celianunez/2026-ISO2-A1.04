package es.uclm.sescam.hceadapter.api;

import java.time.Instant;

/**
 * One failed call to HCE / admission.
 *
 * @param timestamp when the call failed
 * @param operation which operation failed, for example {@code findPatient}
 * @param message   what failed (never patient data)
 */
public record IntegrationFailureDto(Instant timestamp, String operation, String message) {
}
