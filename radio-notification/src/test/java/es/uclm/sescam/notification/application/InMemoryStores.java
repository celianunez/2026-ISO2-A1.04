package es.uclm.sescam.notification.application;

import es.uclm.sescam.notification.domain.DeliveryStatus;
import es.uclm.sescam.notification.domain.Notification;
import es.uclm.sescam.notification.domain.Reminder;
import es.uclm.sescam.notification.domain.ReminderStatus;
import es.uclm.sescam.notification.infrastructure.NotificationRepository;
import es.uclm.sescam.notification.infrastructure.ReminderRepository;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * In-memory stores with the same queries as the JPA repositories, so the unit tests of {@link NotificationService} can
 * follow a flow over several runs (schedule, run, fail, run again). The real queries are checked by the contract test.
 */
final class InMemoryStores {

    private InMemoryStores() {
    }

    /** Assigns identifiers in order, as the database does. */
    private static long assignId(Object entity, Long current, long next) {
        if (current == null) {
            ReflectionTestUtils.setField(entity, "id", next);
            return next;
        }
        return current;
    }

    /** Inbox messages. */
    static final class Notifications implements NotificationRepository {

        private final Map<Long, Notification> rows = new LinkedHashMap<>();
        private long sequence;
        private int inboxQueries;

        @Override
        public Notification save(Notification notification) {
            if (notification.getId() == null) {
                sequence++;
            }
            rows.put(assignId(notification, notification.getId(), sequence), notification);
            return notification;
        }

        @Override
        public List<Notification> findByPatientIdOrderByCreatedAtDescIdDesc(String patientId) {
            inboxQueries++;
            return rows.values().stream()
                    .filter(row -> row.getPatientId().equals(patientId))
                    .sorted(Comparator.comparing(Notification::getCreatedAt).thenComparing(Notification::getId)
                            .reversed())
                    .toList();
        }

        @Override
        public List<Notification> findByDeliveryOrderById(DeliveryStatus delivery) {
            return rows.values().stream().filter(row -> row.getDelivery() == delivery).toList();
        }

        List<Notification> all() {
            return new ArrayList<>(rows.values());
        }

        int inboxQueries() {
            return inboxQueries;
        }
    }

    /** Reminders. */
    static final class Reminders implements ReminderRepository {

        private final Map<Long, Reminder> rows = new LinkedHashMap<>();
        private long sequence;
        private int saves;

        @Override
        public Reminder save(Reminder reminder) {
            if (reminder.getId() == null) {
                sequence++;
            }
            rows.put(assignId(reminder, reminder.getId(), sequence), reminder);
            saves++;
            return reminder;
        }

        @Override
        public Optional<Reminder> findByAppointmentId(long appointmentId) {
            return rows.values().stream().filter(row -> row.getAppointmentId() == appointmentId).findFirst();
        }

        @Override
        public List<Reminder> findByStatusAndDueAtLessThanEqualOrderByDueAt(ReminderStatus status, LocalDateTime now) {
            return rows.values().stream()
                    .filter(row -> row.getStatus() == status && !row.getDueAt().isAfter(now))
                    .sorted(Comparator.comparing(Reminder::getDueAt))
                    .toList();
        }

        List<Reminder> all() {
            return new ArrayList<>(rows.values());
        }

        int saves() {
            return saves;
        }
    }
}
