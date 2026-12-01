package es.uclm.sescam.patient.api;

/**
 * Administrative sex of a patient (the four values of FHIR {@code AdministrativeGender}).
 */
public enum Sex {

    /** Female. */
    FEMALE,

    /** Male. */
    MALE,

    /** Other. */
    OTHER,

    /** Not known or not stated. */
    UNKNOWN
}
