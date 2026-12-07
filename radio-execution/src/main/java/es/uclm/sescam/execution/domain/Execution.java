package es.uclm.sescam.execution.domain;

import es.uclm.sescam.execution.api.IncidentType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * How the test of an appointment was performed (CU-10). There is at most one execution per appointment: the unique
 * constraint on {@code appointment_id} also stops two concurrent submissions. Its incidents are appended later and
 * never deleted. The data are checked by the application service before an execution is created.
 */
@Entity
@Table(name = "executions",
        uniqueConstraints = @UniqueConstraint(name = "uk_executions_appointment", columnNames = "appointment_id"),
        indexes = @Index(name = "idx_executions_request", columnList = "request_id"))
public class Execution {

    /** Longest room or equipment accepted. */
    public static final int MAX_ROOM_LENGTH = 128;

    /** Longest observations accepted. */
    public static final int MAX_OBSERVATIONS_LENGTH = 2000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "request_id", nullable = false, updatable = false)
    private long requestId;

    @Column(name = "appointment_id", nullable = false, updatable = false)
    private long appointmentId;

    @Column(nullable = false, updatable = false)
    private LocalDateTime actualStart;

    @Column(nullable = false, updatable = false)
    private LocalDateTime actualEnd;

    @Column(length = MAX_ROOM_LENGTH, nullable = false, updatable = false)
    private String roomOrEquipment;

    @Column(length = MAX_OBSERVATIONS_LENGTH, nullable = false, updatable = false)
    private String observations;

    @Column(length = 192, nullable = false, updatable = false)
    private String physicianId;

    @Column(nullable = false, updatable = false)
    private Instant recordedAt;

    @OneToMany(mappedBy = "execution")
    @OrderBy("occurredAt ASC, id ASC")
    private List<Incident> incidents = new ArrayList<>();

    protected Execution() {
    }

    private Execution(long requestId, long appointmentId, LocalDateTime actualStart, LocalDateTime actualEnd,
            String roomOrEquipment, String observations, String physicianId, Instant recordedAt) {
        this.requestId = requestId;
        this.appointmentId = appointmentId;
        this.actualStart = Objects.requireNonNull(actualStart, "Actual start is required");
        this.actualEnd = Objects.requireNonNull(actualEnd, "Actual end is required");
        this.roomOrEquipment = Objects.requireNonNull(roomOrEquipment, "Room or equipment is required");
        this.observations = observations == null ? "" : observations;
        this.physicianId = Objects.requireNonNull(physicianId, "Physician is required");
        this.recordedAt = Objects.requireNonNull(recordedAt, "Recording time is required");
    }

    /** Creates the execution of an appointment with data already checked by the application service. */
    public static Execution record(long requestId, long appointmentId, LocalDateTime actualStart,
            LocalDateTime actualEnd, String roomOrEquipment, String observations, String physicianId,
            Instant recordedAt) {
        return new Execution(requestId, appointmentId, actualStart, actualEnd, roomOrEquipment, observations,
                physicianId, recordedAt);
    }

    /**
     * Appends an incident (A1 of CU-10); the incidents already recorded do not change. The caller saves the incident
     * it returns (it is not cascaded).
     */
    public Incident addIncident(IncidentType type, LocalDateTime occurredAt, String description, String recordedBy,
            Instant recordedAt) {
        Incident incident = new Incident(this, type, occurredAt, description, recordedBy, recordedAt);
        incidents.add(incident);
        return incident;
    }

    public Long getId() {
        return id;
    }

    public long getRequestId() {
        return requestId;
    }

    public long getAppointmentId() {
        return appointmentId;
    }

    public LocalDateTime getActualStart() {
        return actualStart;
    }

    public LocalDateTime getActualEnd() {
        return actualEnd;
    }

    public String getRoomOrEquipment() {
        return roomOrEquipment;
    }

    public String getObservations() {
        return observations;
    }

    public String getPhysicianId() {
        return physicianId;
    }

    public Instant getRecordedAt() {
        return recordedAt;
    }

    /** The incidents, in the order they happened. */
    public List<Incident> getIncidents() {
        return Collections.unmodifiableList(incidents);
    }
}
