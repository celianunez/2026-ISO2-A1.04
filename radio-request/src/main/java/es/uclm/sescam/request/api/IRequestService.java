package es.uclm.sescam.request.api;

import java.util.List;
import java.util.Optional;

/**
 * Public contract of the diagnostic requests (CU-06; later CU-07, CU-08, CU-13 and CU-15).
 *
 * <p>This module is the only one that changes the status of a request (D-07). The life cycle is
 * {@code PENDING_APPOINTMENT → SCHEDULED → PERFORMED → REPORTED}, and {@code CANCELLED} from any status before
 * {@code PERFORMED}; illegal transitions are rejected. The operations that move a request along the cycle are added by
 * the contracts of the iterations that need them (D-26): {@code markScheduled} and {@code markUnscheduled} in iteration
 * 3, {@code markPerformed} and {@code markReported} in iteration 4.
 *
 * <p>Permissions are checked with Spring Security (D-09): only physicians create requests. Every new request is
 * audited (D-10).
 */
public interface IRequestService {

    /**
     * Creates a request prescribed by the current user, a physician (CU-06). The request starts in
     * {@link RequestStatus#PENDING_APPOINTMENT} and appears in the pending list of admissions.
     *
     * @param request what the physician prescribes
     * @return the created request
     * @throws InvalidRequestException if a mandatory field is missing, the patient does not exist or is inactive, the
     *                                 test type cannot be requested (CU-23) or the priority is not a configured level
     *                                 (CU-17)
     */
    RequestDto create(NewRequestDto request);

    /**
     * Returns the requests that match all the given filters, newest first. A physician only gets the requests they
     * prescribed (HU-08).
     *
     * @param filters the filters to apply; use {@link RequestFilter#all()} for no filter
     * @return the matching requests, or an empty list if there are none
     * @throws InvalidRequestException if the priority filter is not a configured level (CU-17); it is matched ignoring
     *                                 case (CU-08 E1)
     */
    List<RequestDto> find(RequestFilter filters);

    /**
     * Returns the requests waiting for an appointment, for admissions (CU-13, CU-15): most urgent priority first (rank
     * of the level in CU-17), then the oldest first.
     *
     * @return the requests in {@link RequestStatus#PENDING_APPOINTMENT}, or an empty list if there are none
     */
    List<RequestDto> getPendingForScheduling();

    /**
     * Finds a request by its id. Other modules use it under their own authorization, for example CU-13 to read the
     * patient and the test type of the request that admissions is booking. It is not exposed over REST: it returns the
     * clinical indication and the justification, so an endpoint that shows its result must check the permission like
     * {@link #find} (HU-08). The request returned is audited as a successful {@code READ} (D-10), so a module that
     * checks who the request belongs to calls {@link #findOwnership} first and this only once the access is allowed
     * (D-67). A read by the patient of the request is recorded with the {@code PATIENT} role, also in a session that has
     * other roles (as D-59).
     *
     * @param requestId identifier of the request
     * @return the request, or empty if no request has that id
     */
    Optional<RequestDto> findById(long requestId);

    /**
     * Finds who a request belongs to, to check an access before reading it (D-67). It returns no clinical text and is
     * not audited: the caller records the access it allows or denies. A module that checks the patient or the
     * physician of a request calls this first and {@link #findById} only once the access is allowed, so a denied
     * access never leaves a successful {@code READ} of the request (D-10).
     *
     * @param requestId identifier of the request
     * @return the identifier, patient, prescribing physician and status of the request, or empty if no request has
     *         that id
     */
    Optional<RequestOwnershipDto> findOwnership(long requestId);

    /**
     * Moves a request from {@link RequestStatus#PENDING_APPOINTMENT} to {@link RequestStatus#SCHEDULED} because an
     * appointment has been booked for it (CU-13). It joins the transaction of the caller, so the booking and the change
     * of status commit or roll back together; the change is audited in that same transaction (D-10, D-45).
     *
     * @param requestId identifier of the request
     * @throws es.uclm.sescam.common.api.NotFoundException if no request has that id
     * @throws IllegalStatusTransitionException if the request is not {@link RequestStatus#PENDING_APPOINTMENT}
     */
    void markScheduled(long requestId);

    /**
     * Moves a request from {@link RequestStatus#SCHEDULED} back to {@link RequestStatus#PENDING_APPOINTMENT} because
     * its appointment has been cancelled (CU-01, CU-26), so it returns to the pending list. Same transaction and audit
     * rules as {@link #markScheduled(long)}.
     *
     * @param requestId identifier of the request
     * @throws es.uclm.sescam.common.api.NotFoundException if no request has that id
     * @throws IllegalStatusTransitionException if the request is not {@link RequestStatus#SCHEDULED}
     */
    void markUnscheduled(long requestId);

    /**
     * Moves a request from {@link RequestStatus#SCHEDULED} to {@link RequestStatus#PERFORMED} because its test has been
     * done and its execution recorded (CU-10). Same transaction and audit rules as {@link #markScheduled(long)}: the
     * execution, the change of status and their audit entries commit or roll back together.
     *
     * @param requestId identifier of the request
     * @throws es.uclm.sescam.common.api.NotFoundException if no request has that id
     * @throws IllegalStatusTransitionException if the request is not {@link RequestStatus#SCHEDULED}, for example
     *                                          because its execution has already been recorded
     */
    void markPerformed(long requestId);

    /**
     * Moves a request from {@link RequestStatus#PERFORMED} to {@link RequestStatus#REPORTED} because the first version
     * of its report has been signed (CU-09). Later signatures of new versions do not call it: the request stays
     * {@code REPORTED}. Same transaction and audit rules as {@link #markScheduled(long)}.
     *
     * @param requestId identifier of the request
     * @throws es.uclm.sescam.common.api.NotFoundException if no request has that id
     * @throws IllegalStatusTransitionException if the request is not {@link RequestStatus#PERFORMED}
     */
    void markReported(long requestId);

    /**
     * Changes the priority of a request that is waiting for an appointment (CU-15, admissions). The waiting list
     * follows the new rank at once. The old and new priority and the justification are kept by this module and the
     * change is audited (D-10). Added by the iteration 5 contracts (D-54).
     *
     * @param requestId     identifier of a request in {@link RequestStatus#PENDING_APPOINTMENT}
     * @param priority      code of a priority level configured in CU-17
     * @param justification why the priority changes; mandatory
     * @return the request with its new priority
     * @throws es.uclm.sescam.common.api.NotFoundException if no request has that id
     * @throws InvalidRequestException if the justification is blank ({@code justification}), the priority is not a
     *                                 configured level ({@code priority}) or the request is no longer waiting for an
     *                                 appointment ({@code status}); nothing changes
     */
    RequestDto changePriority(long requestId, String priority, String justification);

    /**
     * Returns the requests of the patient of the session (CU-03), newest prescription first ({@code createdAt}, not
     * the day the test was performed), whoever prescribed them. Only for the patient role. The patient is taken from
     * the session (health card number, D-44), never as a parameter, so another patient's requests cannot be asked for.
     * Unlike {@link #find}, the filter of the prescribing physician (HU-08) never applies: a user who is both patient
     * and physician sees all their own tests. Every request returned is audited (D-10). Added for CU-03 (D-59).
     *
     * @return the requests of the patient of the session, or an empty list if there are none
     * @throws org.springframework.security.access.AccessDeniedException if the session does not have the patient role
     *                                                                    (403 over REST)
     */
    List<RequestDto> findMyRequestsAsPatient();

    // ----- Follow-up series (CU-07, iteration 5 contracts, D-51). Implemented by CU-07-S (#197). -----

    /**
     * Orders a follow-up series for a patient (CU-07). The physician is the current user. The series stores its planned
     * dates and is audited; the requests whose date has already come (for example a first date of today) are created
     * at once in the same transaction, as in CU-06, and the later ones by {@link #generateDueFollowUps()} (D-51).
     *
     * @param series what the physician orders
     * @return the stored series, {@link SeriesStatus#ACTIVE}, with its planned dates
     * @throws es.uclm.sescam.common.api.NotFoundException if the patient does not exist
     * @throws InvalidRequestException if a field is missing or invalid, the test type cannot be requested or is not
     *                                 suitable for follow-up, the priority is not configured, the interval is not
     *                                 positive, there are both or neither of repetitions and end date, or the end date
     *                                 is before the first date (the field says which)
     */
    default FollowUpSeriesDto createFollowUpSeries(NewFollowUpSeriesDto series) {
        throw new UnsupportedOperationException("Not implemented yet: CU-07-S (#197)");
    }

    /**
     * Changes the recurrence of a series of the current physician (A2 of CU-07). The dates still to come are
     * recalculated; the requests already generated do not change. A finished series becomes active again if the new
     * recurrence gives it dates to come. The change is audited.
     *
     * @param seriesId identifier of the series
     * @param change   the new interval and end of the series
     * @return the series with its recalculated dates
     * @throws es.uclm.sescam.common.api.NotFoundException if the series does not exist
     * @throws es.uclm.sescam.common.api.ForbiddenOperationException if it belongs to another physician
     * @throws InvalidRequestException if the series is suspended ({@code status}) or the recurrence is invalid (the
     *                                 field says which)
     */
    default FollowUpSeriesDto modifySeries(long seriesId, FollowUpChangeDto change) {
        throw new UnsupportedOperationException("Not implemented yet: CU-07-S (#197)");
    }

    /**
     * Suspends a series of the current physician (A1 of CU-07): no further request is generated and the generated ones
     * are kept. Suspending a suspended series changes nothing. The change is audited.
     *
     * @param seriesId identifier of the series
     * @return the series, {@link SeriesStatus#SUSPENDED}
     * @throws es.uclm.sescam.common.api.NotFoundException if the series does not exist
     * @throws es.uclm.sescam.common.api.ForbiddenOperationException if it belongs to another physician
     * @throws InvalidRequestException if the series is finished ({@code status})
     */
    default FollowUpSeriesDto suspendSeries(long seriesId) {
        throw new UnsupportedOperationException("Not implemented yet: CU-07-S (#197)");
    }

    /**
     * Returns the series of the current physician (A3 of CU-07), newest first, with their state and planned dates.
     *
     * @return the series, or an empty list if there are none
     */
    default List<FollowUpSeriesDto> findMySeries() {
        throw new UnsupportedOperationException("Not implemented yet: CU-07-S (#197)");
    }

    /**
     * Creates the requests of every active series whose planned date has come (step 5 of CU-07), called every day by
     * the timer of {@code radio-jobs} without a user session. Idempotent: each planned date gets one and only one
     * request, whatever the number of runs, so a run after a failure creates what is missing without duplicates. A
     * failure in one series does not stop the others (E5): it is logged and retried on the next run. A series with no
     * date to come becomes {@link SeriesStatus#FINISHED}. "Today" comes from the injected {@code Clock}, in the time
     * zone of the hospital.
     *
     * @return the number of requests created by this run
     */
    default int generateDueFollowUps() {
        throw new UnsupportedOperationException("Not implemented yet: CU-07-S (#197)");
    }

    // ----- Follow-up calendar (CU-05, iteration 6 contracts, D-65). Implemented by CU-05-S (#255). -----

    /**
     * Returns the follow-up calendar of the patient of the session (CU-05): their {@link SeriesStatus#ACTIVE} series,
     * oldest first, each with its planned dates and the requests already generated. The patient is the one of the
     * session (health card number, D-44), never a parameter, so another patient's calendar cannot be asked for. Every
     * series returned is audited (D-10).
     *
     * @return the active series of the patient, or an empty list if there are none
     * @throws org.springframework.security.access.AccessDeniedException if the caller does not have the patient role
     */
    default List<FollowUpCalendarEntryDto> getFollowUpCalendar() {
        throw new UnsupportedOperationException("Not implemented yet: CU-05-S (#255)");
    }
}
