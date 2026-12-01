package es.uclm.sescam.scheduling.api;

import java.time.Instant;

/**
 * A request of a patient to move an appointment (CU-01), resolved by admissions (CU-26).
 *
 * @param id            identifier of the change request
 * @param appointmentId identifier of the appointment
 * @param patientId     identifier of the patient
 * @param reason        why the patient asked for it; empty if no reason was given
 * @param status        current status
 * @param requestedAt   when the patient asked for it
 * @param answer        why admissions rejected it; empty while pending or if accepted
 */
public record ChangeRequestDto(
        long id,
        long appointmentId,
        String patientId,
        String reason,
        ChangeRequestStatus status,
        Instant requestedAt,
        String answer) {
}
