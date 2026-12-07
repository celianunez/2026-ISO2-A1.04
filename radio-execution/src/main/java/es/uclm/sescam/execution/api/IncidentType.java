package es.uclm.sescam.execution.api;

/**
 * Type of an incident of an execution (HU-10).
 */
public enum IncidentType {
    /** A problem of the equipment or the room. */
    TECHNICAL,
    /** A clinical event during the test. */
    CLINICAL,
    /** The patient did not come, recorded on an existing execution. */
    PATIENT_ABSENT
}
