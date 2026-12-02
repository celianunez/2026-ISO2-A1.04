package es.uclm.sescam.notification.api;

/**
 * What a notification is about (HU-02).
 */
public enum NotificationType {

    /** An appointment has been booked (CU-13). */
    APPOINTMENT_BOOKED,

    /** An appointment has been moved to another slot (CU-26). */
    APPOINTMENT_RESCHEDULED,

    /** An appointment has been cancelled (CU-01, CU-26). */
    APPOINTMENT_CANCELLED,

    /** A change request of the patient has been accepted or rejected (CU-26). */
    CHANGE_REQUEST_RESOLVED,

    /** Reminder of an appointment, with the preparation instructions (CU-02). */
    APPOINTMENT_REMINDER,

    /** A report is available (CU-09, iteration 4). */
    REPORT_AVAILABLE
}
