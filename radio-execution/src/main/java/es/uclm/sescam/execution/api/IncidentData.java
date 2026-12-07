package es.uclm.sescam.execution.api;

import java.time.LocalDateTime;

/**
 * What the physician enters to record an incident of an execution (A1 of CU-10).
 *
 * @param type        type of the incident; mandatory
 * @param occurredAt  when it happened; mandatory, not in the future
 * @param description what happened; mandatory
 */
public record IncidentData(IncidentType type, LocalDateTime occurredAt, String description) {
}
