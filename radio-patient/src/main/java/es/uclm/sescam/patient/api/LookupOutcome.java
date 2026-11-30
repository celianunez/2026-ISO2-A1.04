package es.uclm.sescam.patient.api;

/**
 * What {@link IPatientService#lookUp(String)} found (proposal of the CU-12 requirements review).
 */
public enum LookupOutcome {

    /** The patient is stored locally (active or not): show the record. */
    LOCAL_MATCH,

    /** Not stored locally but HCE has the patient: prefill the registration and wait for admissions to confirm. */
    HCE_MATCH,

    /** Neither the local records nor HCE have the patient: admissions may register them manually. */
    NOT_FOUND,

    /** Not stored locally and HCE cannot be reached: show a warning and allow a manual registration (D-08). */
    HCE_UNAVAILABLE
}
