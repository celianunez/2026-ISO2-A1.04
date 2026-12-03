package es.uclm.sescam.jobs.application;

import es.uclm.sescam.notification.api.INotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The Scheduler of CU-02: at a fixed interval it asks {@code radio-notification} to send the due reminders and the
 * deliveries still pending (step 3 of the main flow).
 *
 * <p>The interval is {@code radio.jobs.reminders.interval} (ISO-8601, default one minute). A failed run is logged and
 * never stops the timer: the next run tries again (E1). The timer is switched on by {@code JobsSchedulingConfig}.
 */
@Component
public class ReminderJob {

    private static final Logger LOG = LoggerFactory.getLogger(ReminderJob.class);

    private final INotificationService notifications;

    /**
     * Creates the job.
     *
     * @param notifications the notification service that sends the reminders
     */
    public ReminderJob(INotificationService notifications) {
        this.notifications = notifications;
    }

    /** One run of the timer. */
    @Scheduled(fixedDelayString = "${radio.jobs.reminders.interval:PT1M}",
            initialDelayString = "${radio.jobs.reminders.initial-delay:PT1M}")
    public void run() {
        try {
            int delivered = notifications.sendDueReminders();
            if (delivered > 0) {
                LOG.info("Reminder job delivered {} message(s)", delivered);
            }
        } catch (RuntimeException failure) {
            LOG.error("Reminder job failed; it runs again at the next interval", failure);
        }
    }
}
