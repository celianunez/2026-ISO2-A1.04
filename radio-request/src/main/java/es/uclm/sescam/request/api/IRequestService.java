package es.uclm.sescam.request.api;

import java.util.List;

/**
 * Public contract of the diagnostic requests (CU-06; later CU-07, CU-08, CU-13 and CU-15).
 *
 * <p>This module is the only one that changes the status of a request (D-07). The life cycle is
 * {@code PENDING_APPOINTMENT → SCHEDULED → PERFORMED → REPORTED}, and {@code CANCELLED} from any status before
 * {@code PERFORMED}; illegal transitions are rejected. The operations that move a request along the cycle
 * ({@code markScheduled}, {@code markPerformed}…) are added by the contracts of the iterations that need them (D-26).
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
}
