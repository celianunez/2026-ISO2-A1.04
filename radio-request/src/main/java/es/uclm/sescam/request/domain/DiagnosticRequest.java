package es.uclm.sescam.request.domain;

import es.uclm.sescam.request.api.IllegalStatusTransitionException;
import es.uclm.sescam.request.api.RequestDto;
import es.uclm.sescam.request.api.RequestStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;

/**
 * A diagnostic request prescribed by a physician (CU-06). Only this class changes its status (D-07): each transition
 * checks the status it starts from and rejects any other with {@link IllegalStatusTransitionException}.
 */
@Entity
@Table(name = "diagnostic_requests", indexes = {
    @Index(name = "idx_requests_status", columnList = "status"),
    @Index(name = "idx_requests_physician", columnList = "physicianId")
})
public class DiagnosticRequest {

    /** Longest clinical indication or justification that is stored. */
    public static final int MAX_TEXT_LENGTH = 2000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Version
    private Long version;

    @Column(length = 192, nullable = false, updatable = false)
    private String patientId;

    @Column(length = 64, nullable = false, updatable = false)
    private String testTypeCode;

    @Column(length = MAX_TEXT_LENGTH, nullable = false, updatable = false)
    private String clinicalIndication;

    @Column(length = MAX_TEXT_LENGTH, nullable = false, updatable = false)
    private String justification;

    @Column(length = 64, nullable = false)
    private String priority;

    @Enumerated(EnumType.STRING)
    @Column(length = 32, nullable = false)
    private RequestStatus status;

    @Column(length = 192, nullable = false, updatable = false)
    private String physicianId;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    protected DiagnosticRequest() {
    }

    /**
     * Creates a request in {@link RequestStatus#PENDING_APPOINTMENT}. The values must already be validated.
     *
     * @param patientId          identifier of an active patient
     * @param testTypeCode       code of a requestable test type
     * @param clinicalIndication clinical indication
     * @param justification      justification of the test
     * @param priority           code of a configured priority level
     * @param physicianId        user id of the prescribing physician
     * @param createdAt          when it was prescribed
     */
    public DiagnosticRequest(String patientId, String testTypeCode, String clinicalIndication, String justification,
            String priority, String physicianId, Instant createdAt) {
        this.patientId = patientId;
        this.testTypeCode = testTypeCode;
        this.clinicalIndication = clinicalIndication;
        this.justification = justification;
        this.priority = priority;
        this.physicianId = physicianId;
        this.createdAt = createdAt;
        this.status = RequestStatus.PENDING_APPOINTMENT;
    }

    /** An appointment has been booked (CU-13): {@code PENDING_APPOINTMENT → SCHEDULED}. */
    public void schedule() {
        move(RequestStatus.PENDING_APPOINTMENT, RequestStatus.SCHEDULED);
    }

    /** Its appointment has been cancelled (CU-01, CU-26): {@code SCHEDULED → PENDING_APPOINTMENT}. */
    public void unschedule() {
        move(RequestStatus.SCHEDULED, RequestStatus.PENDING_APPOINTMENT);
    }

    /** Its execution has been recorded (CU-10): {@code SCHEDULED → PERFORMED}. */
    public void perform() {
        move(RequestStatus.SCHEDULED, RequestStatus.PERFORMED);
    }

    /**
     * Changes the priority of a request that is still waiting for an appointment (CU-15).
     *
     * @param newPriority code of a configured priority level, already validated
     * @return the previous priority
     * @throws IllegalStateException if the request is not {@code PENDING_APPOINTMENT}
     */
    public String changePriority(String newPriority) {
        if (status != RequestStatus.PENDING_APPOINTMENT) {
            throw new IllegalStateException("Request " + id + " is " + status + ", not waiting for an appointment");
        }
        String previous = priority;
        priority = newPriority;
        return previous;
    }

    /** The first version of its report has been signed (CU-09): {@code PERFORMED → REPORTED}. */
    public void report() {
        move(RequestStatus.PERFORMED, RequestStatus.REPORTED);
    }

    private void move(RequestStatus from, RequestStatus to) {
        if (status != from) {
            throw new IllegalStatusTransitionException(id == null ? 0L : id, status, to);
        }
        status = to;
    }

    public Long getId() {
        return id;
    }

    public String getPatientId() {
        return patientId;
    }

    public String getPriority() {
        return priority;
    }

    public RequestStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public RequestDto toDto() {
        // A request that has not been saved yet has no id: 0 is never an id assigned by the database.
        return new RequestDto(id == null ? 0L : id, patientId, testTypeCode, clinicalIndication, justification, priority, status,
                physicianId, createdAt);
    }
}
