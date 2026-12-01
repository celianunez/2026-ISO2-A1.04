package es.uclm.sescam.scheduling.api;

/**
 * Status of a change request.
 */
public enum ChangeRequestStatus {

    /** Waiting for admissions. */
    PENDING,

    /** Accepted: the appointment was moved to a new slot. */
    ACCEPTED,

    /** Rejected: the appointment did not change. */
    REJECTED
}
