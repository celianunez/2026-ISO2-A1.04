package es.uclm.sescam.execution.api;

import es.uclm.sescam.common.api.DomainException;

/**
 * Thrown when an execution cannot be recorded because of the state of the request or the appointment (E1 of CU-10).
 * Mapped to HTTP 400 with the reason, so the client can say what happened. Nothing is saved.
 */
public class ExecutionRejectedException extends DomainException {

    private static final long serialVersionUID = 1L;

    /** Why the execution was rejected. */
    public enum Reason {
        /** The request is not {@code SCHEDULED} (pending, already performed, reported or cancelled). */
        REQUEST_NOT_SCHEDULED,
        /** The appointment is cancelled. */
        APPOINTMENT_CANCELLED,
        /** The appointment has not started yet. */
        APPOINTMENT_NOT_STARTED,
        /**
         * The appointment already has an execution (repeated or concurrent submission). It takes precedence over
         * {@link #REQUEST_NOT_SCHEDULED}, which a repeated submission would also meet because the request is already
         * {@code PERFORMED}.
         */
        ALREADY_RECORDED
    }

    private final Reason reason;

    /**
     * Creates the exception.
     *
     * @param reason  why the execution was rejected
     * @param message what happened, for the client
     */
    public ExecutionRejectedException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    /**
     * Returns why the execution was rejected.
     *
     * @return the reason
     */
    public Reason reason() {
        return reason;
    }
}
