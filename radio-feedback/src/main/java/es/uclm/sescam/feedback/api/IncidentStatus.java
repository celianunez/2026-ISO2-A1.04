package es.uclm.sescam.feedback.api;

/**
 * State of an incident of a patient (CU-04, D-64). In {@code 1.0.0} an incident is created {@link #OPEN} and no
 * screen of the staff changes it yet; the other states are part of the contract so that they can be added without a
 * breaking change.
 */
public enum IncidentStatus {
    /** Sent by the patient, not handled yet. */
    OPEN,
    /** Being handled by the staff. */
    IN_PROGRESS,
    /** Handled: the patient sees it as finished. */
    RESOLVED
}
