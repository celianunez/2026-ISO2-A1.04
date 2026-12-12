package es.uclm.sescam.execution.api;

import java.time.LocalDate;
import java.util.Optional;

/**
 * Public contract of the execution of a test and its incidents (CU-10), also read by the report of CU-09.
 *
 * <p>Only the assigned physician of the request, who is the physician who prescribed it (D-47), records and reads its
 * execution; every write and read is audited (D-10, D-48). The appointment is read through
 * {@code ISchedulingService.findAppointmentById} / {@code findCurrentAppointmentByRequestId} (D-49), and the status of
 * the request is changed only by {@code IRequestService.markPerformed} (D-07). Times are in the time zone of the
 * hospital and "now" comes from an injected {@code Clock}.
 */
public interface IExecutionService {

    /**
     * Records how the test of an appointment was performed and marks its request {@code PERFORMED}. The execution, the
     * change of status ({@code IRequestService.markPerformed}) and the audit entry are written in one transaction: if
     * one fails, nothing is saved. There is at most one execution per appointment: a repeated or concurrent submission
     * for the same appointment is rejected with {@link ExecutionRejectedException.Reason#ALREADY_RECORDED} and leaves no
     * second execution, status change or success audit. {@code ALREADY_RECORDED} takes precedence over
     * {@code REQUEST_NOT_SCHEDULED}: when the appointment already has an execution, that is the reason given, although
     * the request is {@code PERFORMED} by then. Late documentation after the slot has ended is allowed while the
     * request is still {@code SCHEDULED}.
     *
     * @param appointmentId identifier of the appointment, which must belong to a request of the current physician
     * @param data          actual start and end, room or equipment, and observations
     * @return the recorded execution, with no incidents yet
     * @throws es.uclm.sescam.common.api.NotFoundException if the appointment or its request does not exist
     * @throws es.uclm.sescam.common.api.ForbiddenOperationException if the request belongs to another physician
     * @throws ExecutionRejectedException if the request is not {@code SCHEDULED}, the appointment is cancelled or has
     *                                    not started yet, or the execution is already recorded (the reason says which)
     * @throws InvalidExecutionException if the data are invalid: end not after start, a time in the future, or no room
     *                                   or equipment (the field says which)
     */
    ExecutionDto registerExecution(long appointmentId, ExecutionData data);

    /**
     * Appends an incident to a recorded execution (A1 of CU-10). It is audited and does not change the status of the
     * request; incidents are never deleted. A patient who did not come is a {@link IncidentType#PATIENT_ABSENT}
     * incident of an existing execution: a no-show without an execution is outside CU-10.
     *
     * @param executionId identifier of the execution
     * @param data        type, time and description of the incident
     * @return the recorded incident
     * @throws es.uclm.sescam.common.api.NotFoundException if the execution does not exist
     * @throws es.uclm.sescam.common.api.ForbiddenOperationException if its request belongs to another physician
     * @throws InvalidExecutionException if the type or the description is missing or the time is in the future
     */
    IncidentDto registerIncident(long executionId, IncidentData data);

    /**
     * Returns the execution of a request with its incidents (A3 of CU-10, and CU-09 to show it with the report). It is
     * available to the assigned physician while the request is {@code PERFORMED} and also once it is {@code REPORTED};
     * the read is audited (D-10).
     *
     * @param requestId identifier of the request
     * @return the execution with its incidents, oldest first, or empty if the request exists but has no execution yet
     * @throws es.uclm.sescam.common.api.NotFoundException if the request does not exist
     * @throws es.uclm.sescam.common.api.ForbiddenOperationException if the request belongs to another physician
     */
    Optional<ExecutionDto> getExecution(long requestId);

    /**
     * Returns the day a test of the patient of the session was performed (the actual start of its execution), for the
     * test history of CU-03. Only the patient role, and only for the patient's own requests: the patient is the user of
     * the session, whose id is their health card number (D-44). It returns the date and nothing else of the execution,
     * so {@link #getExecution(long)} stays for the physician. The read is audited (D-10). Added by the iteration 5
     * contracts (D-58).
     *
     * @param requestId identifier of the request
     * @return the day of the actual start, in the time zone of the hospital; empty if the request has no execution
     *         (CU-03 then leaves it out of the history)
     * @throws es.uclm.sescam.common.api.NotFoundException if the request does not exist
     * @throws es.uclm.sescam.common.api.ForbiddenOperationException if the current user is not a patient or the request
     *                                                                belongs to another patient (the denied access is
     *                                                                audited)
     */
    Optional<LocalDate> getPerformedOnForPatient(long requestId);
}
