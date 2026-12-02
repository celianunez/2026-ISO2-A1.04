package es.uclm.sescam.scheduling.api;

import java.time.Instant;
import java.util.Optional;

/**
 * A request of a patient to move an appointment (CU-01), resolved by admissions (CU-26). It carries the test type and
 * the current slot of the appointment, so the list of admissions needs no other call.
 *
 * @param id            identifier of the change request
 * @param appointmentId identifier of the appointment
 * @param patientId     identifier of the patient
 * @param testTypeCode  code of the test type of the appointment
 * @param slot          current slot of the appointment
 * @param reason        why the patient asked for it; empty if no reason was given
 * @param status        current status
 * @param requestedAt   when the patient asked for it
 * @param answer        why admissions rejected it; empty while pending, if accepted or if closed
 */
public record ChangeRequestDto(
        long id,
        long appointmentId,
        String patientId,
        String testTypeCode,
        SlotDto slot,
        Optional<String> reason,
        ChangeRequestStatus status,
        Instant requestedAt,
        Optional<String> answer) {
}
