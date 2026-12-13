package es.uclm.sescam.feedback.domain;

import es.uclm.sescam.feedback.api.IncidentDto;
import es.uclm.sescam.feedback.api.IncidentStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Optional;

/**
 * An incident reported by a patient (CU-04, D-64).
 *
 * <p>It is created {@link IncidentStatus#OPEN} and, in {@code 1.0.0}, no screen of the staff changes its status. The
 * description is the text of the patient, already trimmed and validated by the service; the appointment is optional
 * and may be any appointment of the patient, past or future and in any status.
 *
 * <p>The name of the entity carries the module because {@code radio-execution} already has an {@code Incident} entity
 * (the incidents of an execution), and the entity names of a persistence unit must be distinct: with the same name the
 * context of {@code radio-app} did not start.
 */
@Entity
@Table(name = "feedback_incidents", indexes = {
    @Index(name = "idx_feedback_incidents_patient", columnList = "patientId")
})
public class FeedbackIncident {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(length = 192, nullable = false, updatable = false)
    private String patientId;

    @Lob
    @Column(nullable = false, updatable = false)
    private String description;

    @Column(updatable = false)
    private Long appointmentId;

    @Enumerated(EnumType.STRING)
    @Column(length = 32, nullable = false)
    private IncidentStatus status;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    protected FeedbackIncident() {
    }

    private FeedbackIncident(String patientId, String description, Long appointmentId, IncidentStatus status,
            Instant createdAt) {
        this.patientId = patientId;
        this.description = description;
        this.appointmentId = appointmentId;
        this.status = status;
        this.createdAt = createdAt;
    }

    /**
     * Creates an incident {@link IncidentStatus#OPEN} of the patient of the session.
     *
     * @param patientId     health card number of the patient (D-44)
     * @param description   what happened, already trimmed and not empty
     * @param appointmentId the appointment it is about, or {@code null} when it is about none
     * @param createdAt     when it was sent
     * @return the incident to store
     */
    public static FeedbackIncident create(String patientId, String description, Long appointmentId, Instant createdAt) {
        return new FeedbackIncident(patientId, description, appointmentId, IncidentStatus.OPEN, createdAt);
    }

    /**
     * @return the incident as the client receives it
     */
    public IncidentDto toDto() {
        return new IncidentDto(id == null ? 0L : id, patientId, description, Optional.ofNullable(appointmentId), status,
                createdAt);
    }

    /**
     * @return the identifier of the incident
     */
    public Long getId() {
        return id;
    }

    /**
     * @return the health card number of the patient who sent it
     */
    public String getPatientId() {
        return patientId;
    }

    /**
     * @return what happened
     */
    public String getDescription() {
        return description;
    }

    /**
     * @return the appointment it is about, or {@code null} when it is about none
     */
    public Long getAppointmentId() {
        return appointmentId;
    }

    /**
     * @return the state of the incident
     */
    public IncidentStatus getStatus() {
        return status;
    }

    /**
     * @return when it was sent
     */
    public Instant getCreatedAt() {
        return createdAt;
    }
}
