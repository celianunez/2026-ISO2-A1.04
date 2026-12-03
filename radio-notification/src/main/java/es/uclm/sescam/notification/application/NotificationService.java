package es.uclm.sescam.notification.application;

import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.catalogue.api.ICatalogueService;
import es.uclm.sescam.catalogue.api.TestTypeDto;
import es.uclm.sescam.common.api.CurrentUser;
import es.uclm.sescam.common.api.ForbiddenOperationException;
import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.common.api.UserRef;
import es.uclm.sescam.configuration.api.IConfigurationService;
import es.uclm.sescam.notification.api.INotificationService;
import es.uclm.sescam.notification.api.NotificationDto;
import es.uclm.sescam.notification.api.NotificationType;
import es.uclm.sescam.notification.domain.DeliveryStatus;
import es.uclm.sescam.notification.domain.Notification;
import es.uclm.sescam.notification.domain.Reminder;
import es.uclm.sescam.notification.domain.ReminderStatus;
import es.uclm.sescam.notification.domain.ReminderText;
import es.uclm.sescam.notification.infrastructure.NotificationRepository;
import es.uclm.sescam.notification.infrastructure.ReminderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

/**
 * Implementation of {@link INotificationService} (CU-02): the inbox of the patients, the pending reminders of the
 * appointments and their delivery by the Scheduler.
 *
 * <p>{@link #notify}, {@link #scheduleReminder} and {@link #cancelReminder} only change rows and join the transaction
 * of the caller (D-43). {@link #sendDueReminders()} runs in a transaction of its own: it turns the due reminders into
 * inbox messages and then delivers every pending message through the {@link NotificationChannel}; a failed delivery
 * stays pending for the next run (E1). If the run itself fails (the database, not a delivery), it is rolled back
 * whole and repeated on the next run; with the email stub a repeated delivery is harmless.
 *
 * <p>The time comes from the application's {@link Clock} if there is exactly one, otherwise the clock of the hospital
 * (Europe/Madrid), like {@code ConfigurationService}: appointments are stored in local time.
 */
@Service
public class NotificationService implements INotificationService {

    /** Action recorded when a patient reads their inbox (D-10). */
    static final String READ_ACTION = "READ";

    private static final Logger LOG = LoggerFactory.getLogger(NotificationService.class);

    private final NotificationRepository notifications;
    private final ReminderRepository reminders;
    private final IConfigurationService configuration;
    private final ICatalogueService catalogue;
    private final IAuditService audit;
    private final NotificationChannel channel;
    private final Clock clock;

    /**
     * Creates the service used by Spring.
     *
     * @param notifications the store of inbox messages
     * @param reminders     the store of reminders
     * @param configuration source of the reminder lead time (CU-17)
     * @param catalogue     source of the name, room and preparation of a test type (CU-23)
     * @param audit         the audit log where every read of an inbox is recorded
     * @param channel       the channel that delivers the messages
     * @param clocks        the application's clock, if any
     */
    @Autowired
    public NotificationService(NotificationRepository notifications, ReminderRepository reminders,
            IConfigurationService configuration, ICatalogueService catalogue, IAuditService audit,
            NotificationChannel channel, ObjectProvider<Clock> clocks) {
        this(notifications, reminders, configuration, catalogue, audit, channel,
                clocks.getIfUnique(() -> Clock.system(ZoneId.of("Europe/Madrid"))));
    }

    /** Creates the service with a given clock (tests). */
    NotificationService(NotificationRepository notifications, ReminderRepository reminders,
            IConfigurationService configuration, ICatalogueService catalogue, IAuditService audit,
            NotificationChannel channel, Clock clock) {
        this.notifications = notifications;
        this.reminders = reminders;
        this.configuration = configuration;
        this.catalogue = catalogue;
        this.audit = audit;
        this.channel = channel;
        this.clock = clock;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public void notify(String patientId, NotificationType type, String text) {
        notifications.save(Notification.create(patientId, type, text, clock.instant()));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public void scheduleReminder(long appointmentId, String patientId, String testTypeCode, LocalDateTime startsAt) {
        Duration leadTime = configuration.getReminderLeadTime();
        Optional<Reminder> existing = reminders.findByAppointmentId(appointmentId);
        if (existing.isPresent()) {
            existing.get().replace(patientId, testTypeCode, startsAt, leadTime);
            reminders.save(existing.get());
        } else {
            reminders.save(Reminder.schedule(appointmentId, patientId, testTypeCode, startsAt, leadTime));
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public void cancelReminder(long appointmentId) {
        reminders.findByAppointmentId(appointmentId).filter(Reminder::isPending).ifPresent(reminder -> {
            reminder.cancel();
            reminders.save(reminder);
        });
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public int sendDueReminders() {
        LocalDateTime now = LocalDateTime.now(clock);
        for (Reminder reminder : reminders.findByStatusAndDueAtLessThanEqualOrderByDueAt(ReminderStatus.PENDING, now)) {
            if (reminder.isExpired(now)) {
                reminder.markExpired();
                LOG.info("Reminder of appointment {} expired: the appointment started before it was sent",
                        reminder.getAppointmentId());
            } else if (reminder.isDue(now)) {
                notifications.save(Notification.create(reminder.getPatientId(), NotificationType.APPOINTMENT_REMINDER,
                        reminderText(reminder), clock.instant()));
                reminder.markSent();
            }
            reminders.save(reminder);
        }
        return deliverPending();
    }

    /**
     * Delivers every message not delivered yet. A failure of one message never stops the others (E1).
     *
     * @return how many were delivered
     */
    private int deliverPending() {
        int delivered = 0;
        for (Notification message : notifications.findByDeliveryOrderById(DeliveryStatus.PENDING)) {
            try {
                channel.send(message.getPatientId(), message.getText());
                message.markSent(clock.instant());
                delivered++;
            } catch (RuntimeException failure) {
                message.markFailedAttempt();
                LOG.warn("Delivery of notification {} failed (attempt {}); retried on the next run: {}",
                        message.getId(), message.getAttempts(), failure.getMessage());
            }
            notifications.save(message);
        }
        return delivered;
    }

    /**
     * The text of a reminder, with the current name, room and preparation of its test type (A2). If the test type is
     * no longer in the catalogue, the code is shown and the preparation is left out.
     */
    private String reminderText(Reminder reminder) {
        Optional<TestTypeDto> testType = catalogue.findTestType(reminder.getTestTypeCode());
        return ReminderText.build(
                testType.map(TestTypeDto::name).orElse(reminder.getTestTypeCode()),
                testType.map(TestTypeDto::room).orElse(null),
                reminder.getStartsAt(),
                testType.map(TestTypeDto::preparationInstructions).orElse(null));
    }

    /**
     * {@inheritDoc}
     *
     * @throws ForbiddenOperationException if the caller is not that patient (E2, E3)
     */
    @Override
    @Transactional(readOnly = true)
    public List<NotificationDto> getInbox(String patientId) {
        String userId = CurrentUser.findUserId().orElse(null);
        if (!CurrentUser.hasRole(Role.PATIENT) || userId == null || !userId.equals(patientId)) {
            throw new ForbiddenOperationException("A patient can only read their own notifications");
        }
        List<NotificationDto> inbox = notifications.findByPatientIdOrderByCreatedAtDescIdDesc(patientId).stream()
                .map(Notification::toDto)
                .toList();
        audit.record(new UserRef(userId, userId, Role.PATIENT), READ_ACTION, "patient/" + patientId + "/notifications");
        return inbox;
    }
}
