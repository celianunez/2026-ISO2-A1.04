package es.uclm.sescam.request.api;

/**
 * Status of a diagnostic request (HU-08). Only {@code radio-request} changes it (D-07).
 */
public enum RequestStatus {

    /** Prescribed and waiting for an appointment (CU-06). */
    PENDING_APPOINTMENT,

    /** An appointment has been booked (CU-13). */
    SCHEDULED,

    /** The test has been done (CU-10). */
    PERFORMED,

    /** The report has been signed (CU-09). */
    REPORTED,

    /** Cancelled before the test was done. */
    CANCELLED
}
