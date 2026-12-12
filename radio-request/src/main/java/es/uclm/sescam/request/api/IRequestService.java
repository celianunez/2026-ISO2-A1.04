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
     * {@link #find} (HU-08).
     *
     * @param requestId identifier of the request
     * @return the request, or empty if no request has that id
     */
    Optional<RequestDto> findById(long requestId);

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
}
