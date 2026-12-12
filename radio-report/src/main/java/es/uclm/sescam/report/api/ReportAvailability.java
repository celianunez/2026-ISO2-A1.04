package es.uclm.sescam.report.api;

/**
 * State of the report of a test, as the patient sees it (CU-03). A draft is never shown to the patient.
 */
public enum ReportAvailability {
    /** The test has at least one signed version, even if a newer draft exists. */
    AVAILABLE,
    /** The test has no signed version yet. */
    PENDING
}
