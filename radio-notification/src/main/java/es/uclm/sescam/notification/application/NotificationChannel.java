package es.uclm.sescam.notification.application;

/**
 * A way to deliver a message to a patient outside the application (HU-02-T2: decoupled channel). The in-app inbox
 * needs no channel: the message is there as soon as it is stored. The only channel today is the email stub (P-06);
 * a push channel would be another implementation.
 */
public interface NotificationChannel {

    /**
     * Delivers a message to a patient.
     *
     * @param patientId identifier of the patient
     * @param text      text of the message
     * @throws ChannelUnavailableException if the channel cannot deliver it now; it is tried again on the next run
     */
    void send(String patientId, String text);
}
