package es.uclm.sescam.scheduling.api;

import es.uclm.sescam.common.api.DomainException;

/**
 * Thrown when an appointment cannot be booked or moved to a slot. Mapped to HTTP 400; the reason lets the client say
 * why. Nothing is saved.
 */
public class BookingRejectedException extends DomainException {

    private static final long serialVersionUID = 1L;

    /** Why a booking was rejected. */
    public enum Reason {

        /** The request is not in {@code PENDING_APPOINTMENT}. */
        REQUEST_NOT_PENDING,

        /** The patient does not exist or is inactive (CU-12). */
        PATIENT_INACTIVE,

        /** The room is not the room of the test type (CU-23). */
        ROOM_NOT_COMPATIBLE,

        /** The slot does not fit in the opening hours of the room (CU-17). */
        OUTSIDE_OPENING_HOURS,

        /** The start is too soon or too far ahead for the appointment policy (CU-17). */
        OUTSIDE_BOOKING_WINDOW,

        /** Another appointment of the room overlaps the slot. */
        SLOT_TAKEN
    }

    private final Reason reason;

    /**
     * Creates the exception.
     *
     * @param reason  why the booking was rejected; must not be null
     * @param message text for the user and the log
     */
    public BookingRejectedException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    /**
     * Returns why the booking was rejected.
     *
     * @return the reason
     */
    public Reason reason() {
        return reason;
    }
}
