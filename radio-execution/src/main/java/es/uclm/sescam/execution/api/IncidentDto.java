package es.uclm.sescam.execution.api;

import java.time.Instant;
import java.time.LocalDateTime;

/**
 * A recorded incident of an execution. Incidents are never deleted.
 *
 * @param id          identifier of the incident
 * @param executionId identifier of its execution
 * @param type        type of the incident
 * @param occurredAt  when it happened
 * @param description what happened
 * @param recordedBy  user id of the physician who recorded it
 * @param recordedAt  when it was recorded
 */
public record IncidentDto(
        long id,
        long executionId,
        IncidentType type,
        LocalDateTime occurredAt,
        String description,
        String recordedBy,
        Instant recordedAt) {
}
