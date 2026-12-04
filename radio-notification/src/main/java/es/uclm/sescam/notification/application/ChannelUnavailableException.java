package es.uclm.sescam.notification.application;

/**
 * The channel cannot deliver a message now (E1 of CU-02). Never leaves this module: {@code sendDueReminders} catches
 * it, keeps the message pending and tries again on the next run.
 */
public class ChannelUnavailableException extends RuntimeException {

    /**
     * Creates the exception.
     *
     * @param message what failed
     */
    public ChannelUnavailableException(String message) {
        super(message);
    }
}
