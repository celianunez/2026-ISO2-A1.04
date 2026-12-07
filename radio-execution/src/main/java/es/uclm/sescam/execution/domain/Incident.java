package es.uclm.sescam.execution.domain;

import es.uclm.sescam.execution.api.IncidentType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Objects;

/** An incident of an execution (A1 of CU-10). It is only created through {@link Execution#addIncident} and never changes. */
@Entity
@Table(name = "execution_incidents")
public class Incident {

    /** Longest description accepted. */
    public static final int MAX_DESCRIPTION_LENGTH = 1000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "execution_id", nullable = false, updatable = false)
    private Execution execution;

    @Enumerated(EnumType.STRING)
    @Column(length = 32, nullable = false, updatable = false)
    private IncidentType type;

    @Column(nullable = false, updatable = false)
    private LocalDateTime occurredAt;

    @Column(length = MAX_DESCRIPTION_LENGTH, nullable = false, updatable = false)
    private String description;

    @Column(length = 192, nullable = false, updatable = false)
    private String recordedBy;

    @Column(nullable = false, updatable = false)
    private Instant recordedAt;

    protected Incident() {
    }

    Incident(Execution execution, IncidentType type, LocalDateTime occurredAt, String description, String recordedBy,
            Instant recordedAt) {
        this.execution = Objects.requireNonNull(execution, "Execution is required");
        this.type = Objects.requireNonNull(type, "Type is required");
        this.occurredAt = Objects.requireNonNull(occurredAt, "Time is required");
        this.description = Objects.requireNonNull(description, "Description is required");
        this.recordedBy = Objects.requireNonNull(recordedBy, "Physician is required");
        this.recordedAt = Objects.requireNonNull(recordedAt, "Recording time is required");
    }

    public Long getId() {
        return id;
    }

    public Execution getExecution() {
        return execution;
    }

    public IncidentType getType() {
        return type;
    }

    public LocalDateTime getOccurredAt() {
        return occurredAt;
    }

    public String getDescription() {
        return description;
    }

    public String getRecordedBy() {
        return recordedBy;
    }

    public Instant getRecordedAt() {
        return recordedAt;
    }
}
