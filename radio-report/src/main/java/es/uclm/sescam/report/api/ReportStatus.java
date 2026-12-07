package es.uclm.sescam.report.api;

/**
 * Status of a version of a report (CU-09).
 */
public enum ReportStatus {
    /** The unsigned draft, which can still be saved. */
    DRAFT,
    /** A signed version, which is never overwritten. */
    SIGNED
}
