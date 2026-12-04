package es.uclm.sescam.notification.domain;

/**
 * Life cycle of the reminder of an appointment (CU-02).
 */
public enum ReminderStatus {

    /** Waiting for its due time. */
    PENDING,

    /** Written to the inbox of the patient; never sent again. */
    SENT,

    /** The appointment was cancelled or rescheduled (A1): the old reminder is never sent. */
    CANCELLED,

    /** The appointment had already started when the Scheduler ran (the timer was down): not sent. */
    EXPIRED
}
