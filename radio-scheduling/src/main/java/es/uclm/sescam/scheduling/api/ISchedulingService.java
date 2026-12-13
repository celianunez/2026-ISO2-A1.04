package es.uclm.sescam.scheduling.api;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Public contract of the agenda and the appointments: booking (CU-13), the appointments of a patient (CU-01) and the
 * management of appointments and change requests by admissions (CU-26). Worklists (CU-14) and the waiting list (CU-15)
 * come with the contracts of iteration 5 (D-26).
 *
 * <p>Rules shared by every operation that takes a slot (design of CU-13, #111):
 * <ul>
 *   <li>The room must be the room of the test type (CU-23) and the slot lasts the duration of the test type.</li>
 *   <li>The whole slot must fit in the opening hours of the room in force on the date the booking is made, not on
 *       the date of the appointment (CU-17, #95): a schedule change applies to the bookings made from its
 *       {@code validFrom}, and the appointments already booked keep their slot.</li>
 *   <li>Candidate slots start at each opening time of the room and follow each other every
 *       {@code durationMinutes} of the test type, with no gaps; a slot that would end after the closing time is not
 *       offered.</li>
 *   <li>The start must be at least {@code minNoticeHours} after now and at most {@code maxHorizonDays} days ahead
 *       (appointment policy of CU-17).</li>
 *   <li>Slots are half-open intervals: two appointments of the same room overlap when each starts before the other
 *       ends; back-to-back appointments are allowed.</li>
 * </ul>
 *
 * <p>Bookings are serialised per room and per request ({@link #book}, {@link #reschedule}, {@link #acceptChange}), for
 * example with a pessimistic lock on both inside the transaction, so two concurrent bookings cannot both pass the
 * checks. The one that loses gets {@link BookingRejectedException} with {@code SLOT_TAKEN} (the room) or
 * {@code REQUEST_NOT_PENDING} (the request), never the {@code IllegalStatusTransitionException} of
 * {@code markScheduled}.
 *
 * <p>Every change runs in one transaction with its side effects: the change of status of the request
 * ({@code IRequestService.markScheduled} / {@code markUnscheduled}, D-07), the inbox message and the reminder
 * ({@code INotificationService}) and the audit entry ({@code IAuditService.recordInCurrentTransaction}, D-10, D-42). If
 * any of them fails, nothing is saved. Permissions are checked with Spring Security (D-09): admissions books and
 * manages any appointment; a patient only sees and changes their own.
 *
 * <p>The patient behind a request is the user of the session (D-44): for a user with role {@code PATIENT} the
 * corporate user id, {@code CurrentUser.requireUserId()}, is their patient identifier (health card number, CU-12), the
 * same value as {@link AppointmentDto#patientId()}. No other mapping is needed.
 */
public interface ISchedulingService {

    /**
     * Returns the free slots for a test type between two dates (CU-13, admissions), also to physicians, who only consult
     * the agenda and cannot book (CU-08). Only slots that can be booked now are returned: inside the opening hours,
     * inside the booking window of the policy and without overlaps.
     *
     * @param testTypeCode code of a requestable test type
     * @param from         first day to search (inclusive)
     * @param to           last day to search (inclusive)
     * @return the free slots ordered by start time and room, or an empty list if there are none
     * @throws InvalidSlotSearchException if {@code from} is after {@code to}, or the test type does not exist or is
     *                                    not active
     */
    List<SlotDto> findFreeSlots(String testTypeCode, LocalDate from, LocalDate to);

    /**
     * Books an appointment for a pending request (CU-13, admissions). The request moves to {@code SCHEDULED}, the
     * patient gets an inbox message and a pending reminder, and the booking is audited, all in the same transaction.
     * The rules are checked again here, because the slot may have been taken since it was found.
     *
     * @param requestId identifier of a request in {@code PENDING_APPOINTMENT}
     * @param roomCode  room of the slot
     * @param startsAt  start of the slot, in the time zone of the hospital
     * @return the booked appointment, in status {@link AppointmentStatus#BOOKED}
     * @throws es.uclm.sescam.common.api.NotFoundException if the request does not exist
     * @throws BookingRejectedException if the request is not pending (also when a concurrent booking took it first),
     *                                  the patient is inactive, or the slot breaks a rule (the reason says which)
     */
    AppointmentDto book(long requestId, String roomCode, LocalDateTime startsAt);

    /**
     * Returns the future appointments of a patient, not cancelled, ordered by start (CU-01). A patient only reads their
     * own appointments: {@code patientId} must be their user id (D-44). Admissions may read the appointments of any
     * patient (CU-26).
     *
     * @param patientId identifier of the patient (health card number, CU-12)
     * @return the appointments, or an empty list if there are none
     * @throws es.uclm.sescam.common.api.ForbiddenOperationException if a patient asks for the appointments of another
     *                                                                patient
     */
    List<AppointmentDto> getPatientAppointments(String patientId);

    /**
     * The patient confirms that they will attend (CU-01). Confirming an appointment that is already
     * {@link AppointmentStatus#CONFIRMED} changes nothing and returns it.
     *
     * @param appointmentId identifier of the appointment
     * @return the appointment, in status {@link AppointmentStatus#CONFIRMED}
     * @throws es.uclm.sescam.common.api.NotFoundException if the appointment does not exist
     * @throws es.uclm.sescam.common.api.ForbiddenOperationException if it belongs to another patient
     * @throws AppointmentChangeRejectedException if it is in the past or cancelled
     */
    AppointmentDto confirm(long appointmentId);

    /**
     * Cancels an appointment (CU-01 by the patient, CU-26 by admissions). The slot is freed, the request goes back to
     * {@code PENDING_APPOINTMENT}, the pending reminder is cancelled and the patient gets an inbox message. A pending
     * change request of the appointment is closed ({@link ChangeRequestStatus#CLOSED}), so it leaves the list of
     * admissions. If the request is no longer {@code SCHEDULED} (for example, it has been cancelled), the appointment
     * is cancelled without calling {@code markUnscheduled}.
     *
     * @param appointmentId identifier of the appointment
     * @param reason        why it is cancelled; may be empty. When admissions cancels, it is included in the inbox
     *                      message of the patient
     * @return the appointment, in status {@link AppointmentStatus#CANCELLED}
     * @throws es.uclm.sescam.common.api.NotFoundException if the appointment does not exist
     * @throws es.uclm.sescam.common.api.ForbiddenOperationException if a patient cancels the appointment of another
     *                                                                patient
     * @throws AppointmentChangeRejectedException if it is in the past or already cancelled, or if a patient cancels
     *                                            after the cancellation deadline of the policy (CU-17)
     */
    AppointmentDto cancel(long appointmentId, String reason);

    /**
     * The patient asks to move an appointment to another date (CU-01). The request stays pending for admissions
     * (CU-26) and the patient sees its status in their appointments.
     *
     * @param appointmentId identifier of the appointment
     * @param reason        why the patient asks for the change, for example the dates they prefer; may be empty
     * @return the change request, in status {@link ChangeRequestStatus#PENDING}
     * @throws es.uclm.sescam.common.api.NotFoundException if the appointment does not exist
     * @throws es.uclm.sescam.common.api.ForbiddenOperationException if it belongs to another patient
     * @throws AppointmentChangeRejectedException if it is in the past or cancelled, or already has a pending change
     *                                            request
     */
    ChangeRequestDto requestChange(long appointmentId, String reason);

    /**
     * Moves an appointment to another slot (CU-26, admissions), with the same rules as {@link #book}. The old reminder
     * is replaced and the patient gets an inbox message. A pending change request of the appointment is closed
     * ({@link ChangeRequestStatus#CLOSED}): admissions moved it without answering the request.
     *
     * @param appointmentId identifier of the appointment
     * @param roomCode      room of the new slot
     * @param startsAt      start of the new slot
     * @return the appointment with its new slot, in status {@link AppointmentStatus#BOOKED}
     * @throws es.uclm.sescam.common.api.NotFoundException if the appointment does not exist
     * @throws AppointmentChangeRejectedException if it is in the past or cancelled
     * @throws BookingRejectedException if the new slot breaks a rule
     */
    AppointmentDto reschedule(long appointmentId, String roomCode, LocalDateTime startsAt);

    /**
     * Returns the change requests waiting for admissions, oldest first (CU-26). Each one carries the test type and the
     * current slot of its appointment, so admissions can search new slots without reading the appointment.
     *
     * @return the pending change requests, or an empty list if there are none
     */
    List<ChangeRequestDto> getPendingChangeRequests();

    /**
     * Accepts a change request by moving its appointment to a new slot (CU-26, admissions): same effects as
     * {@link #reschedule}, and the patient sees the request as accepted.
     *
     * @param changeRequestId identifier of the change request
     * @param roomCode        room of the new slot
     * @param startsAt        start of the new slot
     * @return the appointment with its new slot
     * @throws es.uclm.sescam.common.api.NotFoundException if the change request does not exist
     * @throws AppointmentChangeRejectedException if the change request is not pending, or its appointment has already
     *                                            started ({@code PAST_APPOINTMENT})
     * @throws BookingRejectedException if the new slot breaks a rule
     */
    AppointmentDto acceptChange(long changeRequestId, String roomCode, LocalDateTime startsAt);

    /**
     * Rejects a change request (CU-26, admissions). The appointment does not change and the patient gets an inbox
     * message with the answer.
     *
     * @param changeRequestId identifier of the change request
     * @param answer          why it is rejected; mandatory
     * @return the change request, in status {@link ChangeRequestStatus#REJECTED}
     * @throws es.uclm.sescam.common.api.NotFoundException if the change request does not exist
     * @throws AppointmentChangeRejectedException if the change request is not pending or the answer is blank
     */
    ChangeRequestDto rejectChange(long changeRequestId, String answer);

    /**
     * Returns the current appointment of a request: the one that is not cancelled ({@link AppointmentStatus#BOOKED} or
     * {@link AppointmentStatus#CONFIRMED}), for example to show its slot in the queue of the physician (CU-10). Added
     * by the iteration 4 contracts, agreed with the owner of this module (D-49).
     *
     * <p>Read-only and not exposed over REST: other modules call it under their own authorization (for CU-10, the
     * physician of the request, D-47). The read is audited as a {@code READ} of the appointment (D-10).
     *
     * @param requestId identifier of the request
     * @return the current appointment, or empty if the request has none (never booked, or every appointment cancelled)
     */
    Optional<AppointmentDto> findCurrentAppointmentByRequestId(long requestId);

    /**
     * Returns an appointment in any status, also {@link AppointmentStatus#CANCELLED}, so that the caller can check it
     * just before acting on it, for example CU-10 before recording an execution: it must belong to the request, not be
     * cancelled and have started. Added by the iteration 4 contracts, agreed with the owner of this module (D-49).
     *
     * <p>Read-only and not exposed over REST, with the same authorization and audit rules as
     * {@link #findCurrentAppointmentByRequestId(long)}.
     *
     * @param appointmentId identifier of the appointment
     * @return the appointment, or empty if no appointment has that id
     */
    Optional<AppointmentDto> findAppointmentById(long appointmentId);

    /**
     * Returns an appointment in any status, like {@link #findAppointmentById(long)}, and locks its row until the
     * transaction of the caller ends (D-50). It is the same lock that admissions takes to move or cancel an appointment
     * (CU-26) and the patient to cancel it (CU-01), so the caller checks and acts on the state committed when the lock
     * is acquired: for example CU-10 cannot record the execution of an appointment that admissions is moving to a later
     * slot. It needs an active transaction of the caller, and must be the first read of that appointment in it.
     *
     * <p>Not exposed over REST, with the same authorization and audit rules as
     * {@link #findCurrentAppointmentByRequestId(long)}.
     *
     * @param appointmentId identifier of the appointment
     * @return the appointment, or empty if no appointment has that id
     */
    Optional<AppointmentDto> findAppointmentForUpdate(long appointmentId);

    /**
     * Finds who an appointment belongs to, to check an access before reading it (D-69, as D-67 for the requests). It
     * returns no clinical data (not the test type, the room nor the slot) and is not audited: the caller records the
     * access it allows or denies. A module that checks the patient of an appointment calls this first and
     * {@link #findAppointmentById(long)} only once the access is allowed, so a denied access never leaves a successful
     * {@code READ} of another patient's appointment (D-10).
     *
     * <p>Read-only and not exposed over REST, with the same authorization rules as
     * {@link #findCurrentAppointmentByRequestId(long)}: the caller checks its own permissions.
     *
     * @param appointmentId identifier of the appointment
     * @return the identifier, patient and status of the appointment, or empty if no appointment has that id
     */
    Optional<AppointmentOwnershipDto> findAppointmentOwnership(long appointmentId);

    /**
     * Returns every appointment of a patient, in any status: the past ones, the future ones and the cancelled ones,
     * newest first (D-69). {@link #getPatientAppointments(String)} returns only the future ones that are not cancelled,
     * which is the agenda of the patient (CU-01); this one is the complete list, for the patient to choose the
     * appointment an incident is about (CU-04, D-64).
     *
     * <p>A patient only reads their own appointments: {@code patientId} must be their user id (D-44). Every
     * appointment returned is audited as a {@code READ} (D-10), as in {@link #getPatientAppointments(String)}.
     *
     * @param patientId identifier of the patient (health card number, CU-12)
     * @return the appointments of the patient, or an empty list if they have none
     * @throws es.uclm.sescam.common.api.ForbiddenOperationException if a patient asks for the appointments of another
     *                                                                patient
     */
    List<AppointmentDto> getPatientAppointmentsInAnyStatus(String patientId);

    // ----- Iteration 5 contracts (#194). Default methods until their use case implements them in SchedulingFacade. ---

    /**
     * Returns the appointments of a day in time order, for the daily worklist (CU-14, admissions), as they are at the
     * moment of the call, including the cancelled ones with their status, so that <i>Refresh</i> shows the
     * cancellations made since the list was loaded (A2 of CU-14); {@link #reassign} still rejects a cancelled
     * appointment. The client groups them by room and professional. Added by the iteration 5 contracts (D-52).
     *
     * @param date   the day
     * @param filter room or equipment and professional; {@link WorklistFilter#all()} for none
     * @return the appointments of the day with their professional, or an empty list if there are none
     */
    default List<WorklistEntryDto> getDailyWorklist(LocalDate date, WorklistFilter filter) {
        throw new UnsupportedOperationException("Not implemented yet: CU-14-S (#203)");
    }

    /**
     * Moves an appointment of the worklist to another compatible room or assigns it a professional, at the same time
     * (step 4 of CU-14, admissions). The room is checked and locked as in {@link #book}, so it cannot overlap another
     * appointment; the change is audited and, when the room changes, the patient gets an inbox message, in the same
     * transaction (D-43). The professional is a user id that this module does not check against the users (D-09):
     * the client offers the professionals (D-52). Added by the iteration 5 contracts.
     *
     * @param appointmentId identifier of the appointment
     * @param target        the new room, the professional, or both
     * @return the appointment with its new room and professional
     * @throws es.uclm.sescam.common.api.NotFoundException if the appointment does not exist
     * @throws AppointmentChangeRejectedException if it is cancelled or has already started
     * @throws BookingRejectedException if the room is not compatible with the test type ({@code ROOM_NOT_COMPATIBLE}),
     *                                  is closed at that time ({@code OUTSIDE_OPENING_HOURS}) or is busy
     *                                  ({@code SLOT_TAKEN}); nothing changes
     */
    default WorklistEntryDto reassign(long appointmentId, ReassignmentDto target) {
        throw new UnsupportedOperationException("Not implemented yet: CU-14-S (#203)");
    }

    /**
     * Returns the waiting list (CU-15, admissions): the requests waiting for an appointment, ordered by the rank of
     * their priority level (CU-17), then the oldest first, then the lowest id, with their waiting time. Added by the
     * iteration 5 contracts.
     *
     * @return the waiting requests, or an empty list if there are none
     */
    default List<WaitingRequestDto> getWaitingList() {
        throw new UnsupportedOperationException("Not implemented yet: CU-15-S (#206)");
    }

    /**
     * Returns the proposals for the slots freed by cancellations (A1 of CU-15, admissions), computed when it is called,
     * with no event bus (D-12) and no stored state (D-53): each future slot of a cancelled appointment that is still
     * free gets the most prioritised waiting request of the same test type. A slot with no compatible waiting request
     * gets no proposal (E3). A proposal books nothing.
     *
     * @return the proposals, ordered by the start of the slot, or an empty list if there are none
     */
    default List<FreedSlotProposalDto> getFreedSlotProposals() {
        throw new UnsupportedOperationException("Not implemented yet: CU-15-S (#206)");
    }
}
