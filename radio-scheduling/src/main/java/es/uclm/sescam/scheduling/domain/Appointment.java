package es.uclm.sescam.scheduling.domain;

import es.uclm.sescam.scheduling.api.AppointmentStatus;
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
import java.time.LocalDateTime;
import java.util.Objects;

/** A diagnostic appointment that retains the slot selected when it was booked. */
@Entity
@Table(name = "appointments", indexes = @Index(name = "idx_appointments_room_start",
        columnList = "room_code, starts_at"))
public class Appointment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Version
    private Long version;

    @Column(nullable = false, updatable = false)
    private long requestId;

    @Column(length = 192, nullable = false, updatable = false)
    private String patientId;

    @Column(length = 64, nullable = false, updatable = false)
    private String testTypeCode;

    @Column(name = "room_code", length = 64, nullable = false)
    private String roomCode;

    @Column(name = "starts_at", nullable = false)
    private LocalDateTime startsAt;

    @Column(nullable = false)
    private LocalDateTime endsAt;

    @Column(nullable = false)
    private Instant bookedAt;

    /** Professional that performs the test; empty until admissions assigns one (CU-14, D-52). */
    @Column(name = "professional_id", length = 192)
    private String professionalId;

    @Enumerated(EnumType.STRING)
    @Column(length = 32, nullable = false)
    private AppointmentStatus status;

    protected Appointment() {
    }

    private Appointment(long requestId, String patientId, String testTypeCode, Slot slot, Instant bookedAt) {
        this.requestId = requestId;
        this.patientId = Objects.requireNonNull(patientId, "Patient identifier is required");
        this.testTypeCode = Objects.requireNonNull(testTypeCode, "Test type code is required");
        this.roomCode = slot.roomCode();
        this.startsAt = slot.startsAt();
        this.endsAt = slot.endsAt();
        this.bookedAt = Objects.requireNonNull(bookedAt, "Booking time is required");
        this.status = AppointmentStatus.BOOKED;
    }

    /** Creates a booked appointment for a request and slot already validated by the booking service. */
    public static Appointment book(long requestId, String patientId, String testTypeCode, Slot slot, Instant bookedAt) {
        return new Appointment(requestId, patientId, testTypeCode, slot, bookedAt);
    }

    public Long getId() {
        return id;
    }

    public long getRequestId() {
        return requestId;
    }

    public String getPatientId() {
        return patientId;
    }

    public String getTestTypeCode() {
        return testTypeCode;
    }

    public Slot getSlot() {
        return new Slot(roomCode, startsAt, endsAt);
    }

    public Instant getBookedAt() {
        return bookedAt;
    }

    public AppointmentStatus getStatus() {
        return status;
    }

    /** The professional that performs the test, or {@code null} until admissions assigns one (CU-14, D-52). */
    public String getProfessionalId() {
        return professionalId;
    }

    /** Assigns the professional of the appointment after the service validates the target (CU-14, D-52). */
    public void assignProfessional(String professionalId) {
        this.professionalId = requireText(professionalId, "Professional identifier", 192);
    }

    /**
     * Moves the appointment to another room at the same time (CU-14), keeping its status and booking time: the patient
     * does not have to confirm the appointment again because only the room changes.
     *
     * @param roomCode the new room, already validated by the service
     */
    public void reassignRoom(String roomCode) {
        this.roomCode = requireText(roomCode, "Room code", 64);
    }

    private static String requireText(String value, String name, int maxLength) {
        if (value == null || value.isBlank() || value.strip().length() > maxLength) {
            throw new IllegalArgumentException(name + " is required and must not exceed " + maxLength + " characters");
        }
        return value.strip();
    }

    /** Registers attendance after the service validates the appointment. */
    public void confirm() {
        status = AppointmentStatus.CONFIRMED;
    }

    /** Releases the slot after the service validates the cancellation. */
    public void cancel() {
        status = AppointmentStatus.CANCELLED;
    }

    /**
     * Moves the appointment to another slot already validated by the booking rules (CU-26). The appointment is
     * {@link AppointmentStatus#BOOKED} again, even if the patient had confirmed the old slot, and {@code bookedAt}
     * records the move.
     *
     * @param slot    the new slot
     * @param movedAt when it was moved
     */
    public void moveTo(Slot slot, Instant movedAt) {
        this.roomCode = slot.roomCode();
        this.startsAt = slot.startsAt();
        this.endsAt = slot.endsAt();
        this.bookedAt = Objects.requireNonNull(movedAt, "The time of the move is required");
        this.status = AppointmentStatus.BOOKED;
    }
}
