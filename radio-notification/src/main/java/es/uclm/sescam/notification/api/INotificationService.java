package es.uclm.sescam.notification.api;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Public contract of the notifications to the patients (CU-02): the inbox and the reminders of the appointments.
 *
 * <p>{@link #notify} and {@link #scheduleReminder} only store rows (the inbox message, the pending reminder) and join
 * the transaction of the caller, so a booking that commits always has its notice and one that rolls back has none.
 * Nothing is sent inside that transaction: {@code radio-jobs} calls {@link #sendDueReminders()} later, which delivers
 * through the channel (in-app inbox, email stub) and retries what failed on its next run (proposal of the CU-13 design
 * review, #111).
 *
 * <p>The operations take plain values, not DTOs of other modules, so {@code radio-notification} does not depend on
 * {@code radio-scheduling} (no cycle, D-05).
 */
public interface INotificationService {

    /**
     * Stores a message in the inbox of a patient, in the transaction of the caller.
     *
     * @param patientId identifier of the patient (CU-12)
     * @param type      what happened
     * @param text      text to show (fictitious data only, never clinical details beyond the test type)
     */
    void notify(String patientId, NotificationType type, String text);

    /**
     * Stores the pending reminder of an appointment, in the transaction of the caller. It will be due at
     * {@code startsAt} minus the reminder lead time configured in CU-17, and it includes the preparation instructions
     * of the test type (CU-23). A second call for the same appointment replaces the pending reminder.
     *
     * @param appointmentId identifier of the appointment
     * @param patientId     identifier of the patient
     * @param testTypeCode  code of the test type
     * @param startsAt      start of the appointment, in the time zone of the hospital
     */
    void scheduleReminder(long appointmentId, String patientId, String testTypeCode, LocalDateTime startsAt);

    /**
     * Cancels the pending reminder of an appointment that has been cancelled or rescheduled (HU-02: the old reminder is
     * no longer sent), in the transaction of the caller, like {@link #notify} and {@link #scheduleReminder}: if the
     * caller rolls back, the reminder stays pending. Nothing happens if it has no pending reminder.
     *
     * @param appointmentId identifier of the appointment
     */
    void cancelReminder(long appointmentId);

    /**
     * Sends the reminders that are due and the deliveries still pending. Called by the timer of {@code radio-jobs}. A
     * failed delivery stays pending and is retried on the next run; it never throws because of one delivery.
     *
     * @return how many messages were delivered in this run
     */
    int sendDueReminders();

    /**
     * Returns the inbox of a patient, newest first. A patient only reads their own inbox (checked with Spring
     * Security, D-09).
     *
     * @param patientId identifier of the patient
     * @return the messages of the patient, or an empty list if there are none
     */
    List<NotificationDto> getInbox(String patientId);
}
