package es.uclm.sescam.feedback.api;

import java.time.Instant;
import java.util.Optional;

/**
 * An incident of a patient (CU-04).
 *
 * @param id            identifier of the incident
 * @param patientId     identifier of the patient who sent it (health card number, D-44)
 * @param description   what happened, trimmed
 * @param appointmentId the appointment of the patient it is about; empty when it is about none
 * @param status        its state; {@link IncidentStatus#OPEN} when it is sent
 * @param createdAt     when it was sent
 */
public record IncidentDto(long id, String patientId, String description, Optional<Long> appointmentId,
                          IncidentStatus status, Instant createdAt) {
}
