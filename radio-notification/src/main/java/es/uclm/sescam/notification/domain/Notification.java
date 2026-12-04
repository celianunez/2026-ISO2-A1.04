package es.uclm.sescam.notification.domain;

import es.uclm.sescam.common.api.DomainException;
import es.uclm.sescam.notification.api.NotificationDto;
import es.uclm.sescam.notification.api.NotificationType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;

/**
 * A message in the inbox of a patient (CU-02), and the state of its delivery through the channel.
 *
 * <p>The message is visible in the inbox as soon as it is stored. Its delivery through the channel (email stub) is
 * done later by the Scheduler: if the channel fails, the message stays {@link DeliveryStatus#PENDING} and is tried
 * again on the next run (E1); once delivered it is never sent again.
 */
@Entity
@Table(name = "notification", indexes = @Index(name = "ix_notification_patient", columnList = "patient_id"))
public class Notification {

    /** Longest patient identifier that is stored. */
    public static final int MAX_PATIENT_ID_LENGTH = 64;

    /** Longest text that is stored. */
    public static final int MAX_TEXT_LENGTH = 1000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "patient_id", nullable = false, length = MAX_PATIENT_ID_LENGTH)
    private String patientId;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 32)
    private NotificationType type;

    @Column(name = "text", nullable = false, length = MAX_TEXT_LENGTH)
    private String text;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "delivery", nullable = false, length = 16)
    private DeliveryStatus delivery;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "sent_at")
    private Instant sentAt;

    /** For JPA only. */
    protected Notification() {
    }

    private Notification(String patientId, NotificationType type, String text, Instant createdAt) {
        this.patientId = patientId;
        this.type = type;
        this.text = text;
        this.createdAt = createdAt;
        this.delivery = DeliveryStatus.PENDING;
    }

    /**
     * Creates a message for the inbox of a patient, not delivered yet.
     *
     * @param patientId identifier of the patient; must not be blank
     * @param type      what it is about; must not be null
     * @param text      text to show; must not be blank
     * @param now       when it is stored
     * @return the new message
     * @throws DomainException if a value is missing or too long
     */
    public static Notification create(String patientId, NotificationType type, String text, Instant now) {
        String patient = requireText(patientId, "patient identifier", MAX_PATIENT_ID_LENGTH);
        if (type == null) {
            throw new DomainException("The notification type is required");
        }
        String body = requireText(text, "notification text", MAX_TEXT_LENGTH);
        return new Notification(patient, type, body, Objects.requireNonNull(now, "now"));
    }

    /**
     * Records a successful delivery through the channel.
     *
     * @param now when it was delivered
     */
    public void markSent(Instant now) {
        this.delivery = DeliveryStatus.SENT;
        this.sentAt = Objects.requireNonNull(now, "now");
    }

    /** Records a failed delivery: the message stays pending and is tried again on the next run (E1). */
    public void markFailedAttempt() {
        this.attempts++;
    }

    /**
     * The message as the inbox shows it.
     *
     * @return the public view of the message
     */
    public NotificationDto toDto() {
        return new NotificationDto(id, type, text, createdAt);
    }

    static String requireText(String value, String name, int maxLength) {
        if (value == null || value.isBlank()) {
            throw new DomainException("The " + name + " is required");
        }
        String trimmed = value.strip();
        if (trimmed.length() > maxLength) {
            throw new DomainException("The " + name + " is longer than " + maxLength + " characters");
        }
        return trimmed;
    }

    public Long getId() {
        return id;
    }

    public String getPatientId() {
        return patientId;
    }

    public NotificationType getType() {
        return type;
    }

    public String getText() {
        return text;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public DeliveryStatus getDelivery() {
        return delivery;
    }

    public int getAttempts() {
        return attempts;
    }

    public Instant getSentAt() {
        return sentAt;
    }
}
