package es.uclm.sescam.request.api;

/**
 * State of a follow-up series (CU-07).
 */
public enum SeriesStatus {
    /** Its due requests are generated on their dates. */
    ACTIVE,
    /** Suspended by the physician: no further request is generated; the generated ones are kept. */
    SUSPENDED,
    /** Every planned date has its request, or the end date has passed: nothing else will be generated. */
    FINISHED
}
