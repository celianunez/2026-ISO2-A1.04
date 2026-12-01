package es.uclm.sescam.scheduling.api;

/**
 * Status of an appointment.
 */
public enum AppointmentStatus {

    /** Booked by admissions (CU-13) or moved to another slot (CU-26). */
    BOOKED,

    /** The patient has confirmed that they will attend (CU-01). */
    CONFIRMED,

    /** Cancelled by the patient or by admissions; its slot is free again (CU-01, CU-26). */
    CANCELLED
}
