package es.uclm.sescam.pacsadapter.api;

import java.time.Instant;

/**
 * One failed call to the RIS/PACS.
 *
 * @param timestamp when the call failed
 * @param operation which operation failed, for example {@code findStudies}
 * @param message   what failed (never patient data)
 */
public record PacsFailureDto(Instant timestamp, String operation, String message) {
}
