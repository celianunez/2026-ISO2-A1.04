package es.uclm.sescam.scheduling.application;

import es.uclm.sescam.catalogue.api.ICatalogueService;
import es.uclm.sescam.catalogue.api.TestTypeDto;
import es.uclm.sescam.configuration.api.AppointmentPolicyDto;
import es.uclm.sescam.configuration.api.IConfigurationService;
import es.uclm.sescam.configuration.api.OpeningHoursDto;
import es.uclm.sescam.scheduling.api.BookingRejectedException;
import es.uclm.sescam.scheduling.api.BookingRejectedException.Reason;
import es.uclm.sescam.scheduling.domain.Slot;
import es.uclm.sescam.scheduling.infrastructure.AppointmentRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.OptionalLong;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.IntStream;

/** Shared booking and rescheduling rules for the single-process scheduling application. */
@Component
public class BookingRules {

    private final AppointmentRepository appointments;
    private final ICatalogueService catalogue;
    private final IConfigurationService configuration;
    private final List<ReentrantLock> bookingLocks = IntStream.range(0, 64)
            .mapToObj(index -> new ReentrantLock()).toList();

    public BookingRules(AppointmentRepository appointments, ICatalogueService catalogue,
                        IConfigurationService configuration) {
        this.appointments = appointments;
        this.catalogue = catalogue;
        this.configuration = configuration;
    }

    /** Returns the active test type if it is compatible with the target room. */
    public TestTypeDto requireCompatibleTestType(String testTypeCode, String roomCode) {
        return catalogue.findTestType(testTypeCode)
                .filter(testType -> testType.active() && testType.room().equals(roomCode))
                .orElseThrow(() -> new BookingRejectedException(Reason.ROOM_NOT_COMPATIBLE,
                        "The room is not compatible with the request"));
    }

    /** Checks whether a slot may be booked as a new appointment. */
    public void check(Slot slot, int duration, ZonedDateTime now) {
        check(slot, duration, now, OptionalLong.empty());
    }

    /** Checks a move while ignoring only the appointment being moved. */
    public void check(Slot slot, int duration, ZonedDateTime now, long appointmentId) {
        check(slot, duration, now, OptionalLong.of(appointmentId));
    }

    /**
     * Checks the new room of an appointment that keeps its time (CU-14): opening hours and overlap, but not the booking
     * window, because the appointment is already booked and admissions is only organising the day.
     */
    public void checkRoomChange(Slot slot, int duration, ZonedDateTime now, long appointmentId) {
        checkAvailability(slot, duration, now.toLocalDate(), OptionalLong.of(appointmentId));
    }

    private void check(Slot slot, int duration, ZonedDateTime now, OptionalLong appointmentId) {
        LocalDateTime start = slot.startsAt();
        LocalDate bookingDate = now.toLocalDate();
        AppointmentPolicyDto policy = configuration.getAppointmentPolicy();
        if (start.isBefore(now.plusHours(policy.minNoticeHours()).toLocalDateTime())
                || start.toLocalDate().isAfter(bookingDate.plusDays(policy.maxHorizonDays()))) {
            throw new BookingRejectedException(Reason.OUTSIDE_BOOKING_WINDOW, "The slot is outside the booking window");
        }
        checkAvailability(slot, duration, bookingDate, appointmentId);
    }

    private void checkAvailability(Slot slot, int duration, LocalDate bookingDate, OptionalLong appointmentId) {
        LocalDateTime start = slot.startsAt();
        boolean available = configuration.getRoomSchedule(slot.roomCode(), bookingDate).stream()
                .filter(hours -> hours.weekday() == start.getDayOfWeek())
                .anyMatch(hours -> fitsOpeningHours(slot, hours, duration));
        if (!available) {
            throw new BookingRejectedException(Reason.OUTSIDE_OPENING_HOURS, "The slot is outside the room schedule");
        }
        boolean overlap = appointmentId.isPresent()
                ? appointments.existsOverlapExcluding(slot, appointmentId.getAsLong())
                : appointments.existsOverlap(slot);
        if (overlap) {
            throw new BookingRejectedException(Reason.SLOT_TAKEN, "The slot is no longer free");
        }
    }

    private static boolean fitsOpeningHours(Slot slot, OpeningHoursDto hours, int duration) {
        LocalDateTime opening = slot.startsAt().toLocalDate().atTime(hours.opening());
        LocalDateTime closing = slot.startsAt().toLocalDate().atTime(hours.closing());
        long offset = Duration.between(opening, slot.startsAt()).toMinutes();
        return !slot.startsAt().isBefore(opening) && !slot.endsAt().isAfter(closing)
                && opening.plusMinutes(offset - offset % duration).equals(slot.startsAt());
    }

    /**
     * Locks the request and target room in a fixed order until the enclosing transaction commits or rolls back.
     * Call inside the transaction, before checking availability or saving the slot.
     */
    public void lock(long requestId, String roomCode) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("Booking locks require an active transaction");
        }
        int room = Math.floorMod(roomCode.hashCode(), bookingLocks.size());
        int request = Math.floorMod(Long.hashCode(requestId), bookingLocks.size());
        ReentrantLock first = bookingLocks.get(Math.min(room, request));
        ReentrantLock second = bookingLocks.get(Math.max(room, request));
        first.lock();
        if (second != first) {
            second.lock();
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (second != first) {
                    second.unlock();
                }
                first.unlock();
            }
        });
    }
}
