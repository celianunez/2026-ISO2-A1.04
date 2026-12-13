package es.uclm.sescam.scheduling.infrastructure;

import es.uclm.sescam.scheduling.api.AppointmentStatus;
import es.uclm.sescam.scheduling.domain.Appointment;
import es.uclm.sescam.scheduling.domain.Slot;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** Stores the appointments owned by {@code radio-scheduling}. */
public interface AppointmentRepository extends JpaRepository<Appointment, Long> {

    List<Appointment> findByPatientIdAndStatusNotAndStartsAtAfterOrderByStartsAtAscIdAsc(
            String patientId, AppointmentStatus excludedStatus, LocalDateTime now);

    /**
     * Every appointment of a patient, in any status (past, future and cancelled), newest first (D-69): the complete
     * list, for the patient to choose the appointment an incident is about (CU-04).
     */
    List<Appointment> findByPatientIdOrderByStartsAtDescIdDesc(String patientId);

    /** Returns the future appointments in the given status, ordered by start and then id. */
    List<Appointment> findByStatusAndStartsAtAfterOrderByStartsAtAscIdAsc(
            AppointmentStatus status, LocalDateTime now);

    /** Every appointment that starts in a half-open interval, cancelled ones included (CU-14, A2). */
    List<Appointment> findByStartsAtGreaterThanEqualAndStartsAtLessThanOrderByStartsAtAscIdAsc(
            LocalDateTime from, LocalDateTime to);

    /** The newest appointment of a request that is not in the excluded status (D-49: the current one). */
    Optional<Appointment> findFirstByRequestIdAndStatusNotOrderByIdDesc(long requestId,
            AppointmentStatus excludedStatus);

    /**
     * Reads only the request of an appointment, without loading the appointment into the persistence context: a
     * later {@link #findForUpdate} then returns the state committed when the lock is acquired, not an older copy.
     */
    @Query("select a.requestId from Appointment a where a.id = :id")
    Optional<Long> findRequestIdById(@Param("id") long id);

    /** Reads only the room of an appointment, before taking the booking locks (CU-14). */
    @Query("select a.roomCode from Appointment a where a.id = :id")
    Optional<String> findRoomCodeById(@Param("id") long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Appointment a where a.id = :id")
    Optional<Appointment> findForUpdate(@Param("id") long id);

    /** Checks whether a non-cancelled appointment occupies any part of the slot. */
    default boolean existsOverlap(Slot slot) {
        return existsByRoomCodeAndStatusNotAndStartsAtLessThanAndEndsAtGreaterThan(
                slot.roomCode(), AppointmentStatus.CANCELLED, slot.endsAt(), slot.startsAt());
    }

    /** Checks for overlap with any occupied appointment other than the one being moved. */
    default boolean existsOverlapExcluding(Slot slot, long appointmentId) {
        return existsByRoomCodeAndStatusNotAndStartsAtLessThanAndEndsAtGreaterThanAndIdNot(
                slot.roomCode(), AppointmentStatus.CANCELLED, slot.endsAt(), slot.startsAt(), appointmentId);
    }

    boolean existsByRoomCodeAndStatusNotAndStartsAtLessThanAndEndsAtGreaterThanAndIdNot(
            String roomCode, AppointmentStatus excludedStatus, LocalDateTime end, LocalDateTime start, long id);

    boolean existsByRoomCodeAndStatusNotAndStartsAtLessThanAndEndsAtGreaterThan(
            String roomCode, AppointmentStatus excludedStatus, LocalDateTime end, LocalDateTime start);
}
