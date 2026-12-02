package es.uclm.sescam.request.api;

import es.uclm.sescam.common.api.DomainException;

/**
 * Thrown when a request cannot move to the asked status from the one it is in, for example booking a request that is
 * already scheduled. Mapped to HTTP 400.
 */
public class IllegalStatusTransitionException extends DomainException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     *
     * @param requestId identifier of the request
     * @param from      status the request is in
     * @param to        status it was asked to move to
     */
    public IllegalStatusTransitionException(long requestId, RequestStatus from, RequestStatus to) {
        super("Request " + requestId + " cannot go from " + from + " to " + to);
    }
}
