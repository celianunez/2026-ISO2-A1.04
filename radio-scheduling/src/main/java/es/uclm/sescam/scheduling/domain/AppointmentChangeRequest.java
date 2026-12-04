package es.uclm.sescam.scheduling.domain;

import es.uclm.sescam.scheduling.api.AppointmentChangeRejectedException;
import es.uclm.sescam.scheduling.api.ChangeRequestStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Lob;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;

@Entity
@Table(name = "appointment_change_requests", indexes = @Index(name = "idx_change_requests_appointment",
        columnList = "appointment_id"))
public class AppointmentChangeRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Version
    private Long version;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "appointment_id", nullable = false, updatable = false)
    private Appointment appointment;

    @Lob
    @Column(updatable = false)
    private String reason;

    @Column(nullable = false, updatable = false)
    private Instant requestedAt;

    @Enumerated(EnumType.STRING)
    @Column(length = 32, nullable = false)
    private ChangeRequestStatus status;

    @Lob
    private String answer;

    protected AppointmentChangeRequest() {
    }

    public AppointmentChangeRequest(Appointment appointment, String reason, Instant requestedAt) {
        this.appointment = appointment;
        this.reason = reason == null || reason.isBlank() ? null : reason.strip();
        this.requestedAt = requestedAt;
        this.status = ChangeRequestStatus.PENDING;
    }

    public Long getId() {
        return id;
    }

    public Appointment getAppointment() {
        return appointment;
    }

    public String getReason() {
        return reason;
    }

    public Instant getRequestedAt() {
        return requestedAt;
    }

    public ChangeRequestStatus getStatus() {
        return status;
    }

    public void close() {
        status = ChangeRequestStatus.CLOSED;
    }

    /** Why admissions rejected it; null while pending, if accepted or if closed. */
    public String getAnswer() {
        return answer;
    }

    /**
     * Admissions rejects the request (CU-26 A3). The appointment does not change.
     *
     * @param answer why it is rejected; mandatory
     * @throws AppointmentChangeRejectedException {@code ANSWER_REQUIRED} if the answer is blank, or
     *                                            {@code CHANGE_NOT_PENDING} if it is no longer pending
     */
    public void reject(String answer) {
        requirePending();
        if (answer == null || answer.isBlank()) {
            throw new AppointmentChangeRejectedException(AppointmentChangeRejectedException.Reason.ANSWER_REQUIRED,
                    "Write the answer for the patient.");
        }
        this.answer = answer.strip();
        status = ChangeRequestStatus.REJECTED;
    }

    /**
     * Admissions accepts the request by moving its appointment (CU-26 A2).
     *
     * @throws AppointmentChangeRejectedException {@code CHANGE_NOT_PENDING} if it is no longer pending
     */
    public void accept() {
        requirePending();
        status = ChangeRequestStatus.ACCEPTED;
    }

    /**
     * Checks that the request can still be accepted or rejected.
     *
     * @throws AppointmentChangeRejectedException {@code CHANGE_NOT_PENDING} if it is no longer pending
     */
    public void requirePending() {
        if (status != ChangeRequestStatus.PENDING) {
            throw new AppointmentChangeRejectedException(AppointmentChangeRejectedException.Reason.CHANGE_NOT_PENDING,
                    "This change request has already been resolved.");
        }
    }
}
