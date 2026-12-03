package es.uclm.sescam.notification.infrastructure;

import es.uclm.sescam.notification.domain.Reminder;
import es.uclm.sescam.notification.domain.ReminderStatus;
import org.springframework.data.repository.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Storage of the reminders, at most one per appointment. A reminder is never deleted: cancelling it only changes its
 * state.
 */
public interface ReminderRepository extends Repository<Reminder, Long> {

    /**
     * Stores a new reminder or the changes of an existing one.
     *
     * @param reminder the reminder to store
     * @return the stored reminder, with its identifier
     */
    Reminder save(Reminder reminder);

    /**
     * Finds the reminder of an appointment, in any state.
     *
     * @param appointmentId identifier of the appointment
     * @return the reminder, or empty if the appointment never had one
     */
    Optional<Reminder> findByAppointmentId(long appointmentId);

    /**
     * Returns the reminders in a state whose due time is at or before a given time, the earliest first.
     *
     * @param status the state, usually {@link ReminderStatus#PENDING}
     * @param now    the current local time of the hospital
     * @return the reminders that are due
     */
    List<Reminder> findByStatusAndDueAtLessThanEqualOrderByDueAt(ReminderStatus status, LocalDateTime now);
}
