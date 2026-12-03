package es.uclm.sescam.scheduling.infrastructure;

import es.uclm.sescam.scheduling.api.AppointmentStatus;
import es.uclm.sescam.scheduling.domain.Appointment;
import es.uclm.sescam.scheduling.domain.Slot;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;

/** Stores the appointments owned by {@code radio-scheduling}. */
public interface AppointmentRepository extends JpaRepository<Appointment, Long> {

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
