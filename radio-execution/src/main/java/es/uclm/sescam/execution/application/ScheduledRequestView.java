package es.uclm.sescam.execution.application;

import es.uclm.sescam.scheduling.api.SlotDto;

/**
 * A scheduled request of the physician with its current appointment, for the queue of *Record execution* (step 1 of
 * CU-10). Internal to this module: it is the JSON of {@code GET /api/executions/scheduled}, not part of the {@code api}.
 *
 * @param requestId     identifier of the request
 * @param appointmentId identifier of its current appointment, the one the execution is recorded for
 * @param testTypeCode  code of the test type
 * @param patientId     identifier of the patient
 * @param slot          room, start and end of the appointment
 */
public record ScheduledRequestView(long requestId, long appointmentId, String testTypeCode, String patientId,
        SlotDto slot) {
}
