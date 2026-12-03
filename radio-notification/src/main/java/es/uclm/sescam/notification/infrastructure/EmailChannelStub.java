package es.uclm.sescam.notification.infrastructure;

import es.uclm.sescam.notification.application.ChannelUnavailableException;
import es.uclm.sescam.notification.application.NotificationChannel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Email channel simulated by a log line (P-06, D-08): no email is ever sent. The text is not logged, only its length,
 * so the log holds no details of the appointment.
 *
 * <p>Failure mode for tests and demos: {@code radio.notification.email.down=true} makes every delivery fail, like the
 * HCE simulator, so E1 (the message stays pending and is retried) can be shown.
 */
@Component
public class EmailChannelStub implements NotificationChannel {

    private static final Logger LOG = LoggerFactory.getLogger(EmailChannelStub.class);

    private final boolean down;

    /**
     * Creates the stub.
     *
     * @param down whether the simulated email server is down
     */
    public EmailChannelStub(@Value("${radio.notification.email.down:false}") boolean down) {
        this.down = down;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void send(String patientId, String text) {
        if (down) {
            throw new ChannelUnavailableException("The simulated email server is down");
        }
        LOG.info("[email stub] message of {} characters delivered to patient {}", text.length(), patientId);
    }
}
