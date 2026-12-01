package es.uclm.sescam.scheduling.api;

import java.time.Instant;
import java.util.Optional;

/**
 * An appointment, as returned by {@link ISchedulingService}. It stores the patient and the test type of its request,
 * so notifications and CU-01 do not need to read the requests.
 *
 * @param id            identifier of the appointment
 * @param requestId     identifier of the request it serves (CU-06)
 * @param patientId     identifier of the patient
 * @param testTypeCode  code of the test type
 * @param slot          room and interval of the appointment
 * @param bookedAt      when it was booked (or last moved)
 * @param status        current status
 * @param changeRequest status of the latest change request of the patient for this appointment; empty if none
 */
public record AppointmentDto(
        long id,
        long requestId,
        String patientId,
        String testTypeCode,
        SlotDto slot,
        Instant bookedAt,
        AppointmentStatus status,
        Optional<ChangeRequestStatus> changeRequest) {
}
