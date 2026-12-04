package es.uclm.sescam.scheduling.api;

import es.uclm.sescam.common.api.DomainException;

/**
 * Thrown when an appointment or a change request cannot be changed in its current state. Mapped to HTTP 400; the reason
 * lets the client say why. Nothing is saved. Changing the appointment of another patient is a
 * {@code ForbiddenOperationException} (403) instead.
 */
public class AppointmentChangeRejectedException extends DomainException {

    private static final long serialVersionUID = 1L;

    /** Why a change was rejected. */
    public enum Reason {

        /** The appointment has already started or is over. */
        PAST_APPOINTMENT,

        /** The appointment is cancelled. */
        CANCELLED_APPOINTMENT,

        /** A patient tries to cancel after the cancellation deadline of the policy (CU-17). */
        CANCELLATION_DEADLINE_PASSED,

        /** The appointment already has a pending change request. */
        CHANGE_ALREADY_PENDING,

        /** The change request has already been accepted, rejected or closed. */
        CHANGE_NOT_PENDING,

        /** A change request is rejected without an answer. */
        ANSWER_REQUIRED
    }

    private final Reason reason;

    /**
     * Creates the exception.
     *
     * @param reason  why the change was rejected; must not be null
     * @param message text for the user and the log
     */
    public AppointmentChangeRejectedException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    /**
     * Returns why the change was rejected.
     *
     * @return the reason
     */
    public Reason reason() {
        return reason;
    }
}
