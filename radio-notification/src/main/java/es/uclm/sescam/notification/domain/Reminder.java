package es.uclm.sescam.notification.domain;

import es.uclm.sescam.common.api.DomainException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Duration;
import java.time.LocalDateTime;

/**
 * The reminder of one appointment (CU-02): due at the start of the appointment minus the reminder lead time of CU-17.
 *
 * <p>There is at most one reminder per appointment: scheduling it again {@linkplain #replace replaces} it, which is
 * how a reschedule works whether the caller cancels first or not (A1). Times are local times of the hospital, like the
 * appointment.
 *
 * <p>Rules agreed by the owner on 03/12/2026: a reminder whose due time has already passed when it is scheduled (late
 * booking) is sent on the next run of the Scheduler; one whose appointment has already started when the Scheduler runs
 * is {@linkplain #markExpired() expired} and never sent.
 */
@Entity
@Table(name = "reminder", uniqueConstraints = @UniqueConstraint(name = "uk_reminder_appointment",
        columnNames = "appointment_id"))
public class Reminder {

    /** Longest test type code that is stored (as in the catalogue). */
    public static final int MAX_TEST_TYPE_LENGTH = 32;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "appointment_id", nullable = false)
    private long appointmentId;

    @Column(name = "patient_id", nullable = false, length = Notification.MAX_PATIENT_ID_LENGTH)
    private String patientId;

    @Column(name = "test_type_code", nullable = false, length = MAX_TEST_TYPE_LENGTH)
    private String testTypeCode;

    @Column(name = "starts_at", nullable = false)
    private LocalDateTime startsAt;

    @Column(name = "due_at", nullable = false)
    private LocalDateTime dueAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private ReminderStatus status;

    /** For JPA only. */
    protected Reminder() {
    }

    private Reminder(long appointmentId) {
        this.appointmentId = appointmentId;
    }

    /**
     * Creates the pending reminder of an appointment.
     *
     * @param appointmentId identifier of the appointment
     * @param patientId     identifier of the patient; must not be blank
     * @param testTypeCode  code of the test type; must not be blank
     * @param startsAt      start of the appointment; must not be null
     * @param leadTime      how long before the start it is due; must not be null or negative
     * @return the pending reminder
     * @throws DomainException if a value is missing or invalid
     */
    public static Reminder schedule(long appointmentId, String patientId, String testTypeCode, LocalDateTime startsAt,
            Duration leadTime) {
        Reminder reminder = new Reminder(appointmentId);
        reminder.replace(patientId, testTypeCode, startsAt, leadTime);
        return reminder;
    }

    /**
     * Replaces the reminder with the new data of the appointment, pending again whatever its state was (a reschedule
     * after a cancellation also gets its reminder).
     *
     * @param patientId    identifier of the patient; must not be blank
     * @param testTypeCode code of the test type; must not be blank
     * @param startsAt     new start of the appointment; must not be null
     * @param leadTime     how long before the start it is due; must not be null or negative
     * @throws DomainException if a value is missing or invalid
     */
    public void replace(String patientId, String testTypeCode, LocalDateTime startsAt, Duration leadTime) {
        String patient = Notification.requireText(patientId, "patient identifier", Notification.MAX_PATIENT_ID_LENGTH);
        String testType = Notification.requireText(testTypeCode, "test type code", MAX_TEST_TYPE_LENGTH);
        if (startsAt == null) {
            throw new DomainException("The start of the appointment is required");
        }
        if (leadTime == null || leadTime.isNegative()) {
            throw new DomainException("The reminder lead time must be zero or positive");
        }
        this.patientId = patient;
        this.testTypeCode = testType;
        this.startsAt = startsAt;
        this.dueAt = startsAt.minus(leadTime);
        this.status = ReminderStatus.PENDING;
    }

    /** Cancels the reminder (A1): it will never be sent. */
    public void cancel() {
        this.status = ReminderStatus.CANCELLED;
    }

    /**
     * Whether the reminder must be sent now: it is pending and its due time has been reached.
     *
     * @param now current local time of the hospital
     * @return {@code true} from the due time on, while it is pending
     */
    public boolean isDue(LocalDateTime now) {
        return isPending() && !now.isBefore(dueAt);
    }

    /**
     * Whether the appointment has already started while the reminder is still pending.
     *
     * @param now current local time of the hospital
     * @return {@code true} from the start of the appointment on, while it is pending
     */
    public boolean isExpired(LocalDateTime now) {
        return isPending() && !now.isBefore(startsAt);
    }

    /**
     * Whether the reminder is still waiting to be sent.
     *
     * @return {@code true} if it is pending
     */
    public boolean isPending() {
        return status == ReminderStatus.PENDING;
    }

    /** Records that the reminder has been written to the inbox. */
    public void markSent() {
        requirePending();
        this.status = ReminderStatus.SENT;
    }

    /** Records that the appointment started before the reminder could be sent. */
    public void markExpired() {
        requirePending();
        this.status = ReminderStatus.EXPIRED;
    }

    private void requirePending() {
        if (!isPending()) {
            throw new DomainException("The reminder of appointment " + appointmentId + " is not pending");
        }
    }

    public Long getId() {
        return id;
    }

    public long getAppointmentId() {
        return appointmentId;
    }

    public String getPatientId() {
        return patientId;
    }

    public String getTestTypeCode() {
        return testTypeCode;
    }

    public LocalDateTime getStartsAt() {
        return startsAt;
    }

    public LocalDateTime getDueAt() {
        return dueAt;
    }

    public ReminderStatus getStatus() {
        return status;
    }
}
