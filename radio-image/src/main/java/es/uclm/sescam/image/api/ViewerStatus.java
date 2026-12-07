package es.uclm.sescam.image.api;

/**
 * Outcome of opening the viewer of a request (CU-25).
 */
public enum ViewerStatus {
    /** The request has at least one study and its viewer URL. */
    AVAILABLE,
    /** The request has no study in the PACS yet (A1 of CU-25). */
    NO_IMAGES,
    /** The PACS cannot be reached; the physician can keep writing the report (E1 of CU-25). */
    PACS_UNAVAILABLE
}
