package es.uclm.sescam.scheduling.application;

import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.catalogue.api.ICatalogueService;
import es.uclm.sescam.catalogue.api.TestTypeDto;
import es.uclm.sescam.common.api.CurrentUser;
import es.uclm.sescam.common.api.DomainException;
import es.uclm.sescam.common.api.NotFoundException;
import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.common.api.UserRef;
import es.uclm.sescam.configuration.api.AppointmentPolicyDto;
import es.uclm.sescam.configuration.api.IConfigurationService;
import es.uclm.sescam.configuration.api.OpeningHoursDto;
import es.uclm.sescam.notification.api.INotificationService;
import es.uclm.sescam.notification.api.NotificationType;
import es.uclm.sescam.patient.api.IPatientService;
import es.uclm.sescam.patient.api.PatientDto;
import es.uclm.sescam.request.api.IRequestService;
import es.uclm.sescam.request.api.IllegalStatusTransitionException;
import es.uclm.sescam.request.api.RequestDto;
import es.uclm.sescam.request.api.RequestStatus;
import es.uclm.sescam.scheduling.api.AppointmentDto;
import es.uclm.sescam.scheduling.api.BookingRejectedException;
import es.uclm.sescam.scheduling.api.BookingRejectedException.Reason;
import es.uclm.sescam.scheduling.api.InvalidSlotSearchException;
import es.uclm.sescam.scheduling.api.SlotDto;
import es.uclm.sescam.scheduling.domain.Appointment;
import es.uclm.sescam.scheduling.domain.Slot;
import es.uclm.sescam.scheduling.infrastructure.AppointmentRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.IntStream;

@Service
public class SchedulingService {

    private static final ZoneId HOSPITAL_ZONE = ZoneId.of("Europe/Madrid");

    private final AppointmentRepository appointments;
    private final ICatalogueService catalogue;
    private final IConfigurationService configuration;
    private final IRequestService requests;
    private final IPatientService patients;
    private final ObjectProvider<INotificationService> notifications;
    private final IAuditService audit;
    private final Clock clock;
    private final List<ReentrantLock> bookingLocks = IntStream.range(0, 64)
            .mapToObj(index -> new ReentrantLock()).toList();

    public SchedulingService(AppointmentRepository appointments, ICatalogueService catalogue,
                             IConfigurationService configuration, IRequestService requests, IPatientService patients,
                             ObjectProvider<INotificationService> notifications, IAuditService audit,
                             ObjectProvider<Clock> clocks) {
        this.appointments = appointments;
        this.catalogue = catalogue;
        this.configuration = configuration;
        this.requests = requests;
        this.patients = patients;
        this.notifications = notifications;
        this.audit = audit;
        this.clock = clocks.getIfUnique(Clock::systemUTC);
    }

    @PreAuthorize("hasRole('ADMISSIONS')")
    @Transactional
    public AppointmentDto book(long requestId, String roomCode, LocalDateTime startsAt) {
        if (requestId <= 0 || roomCode == null || roomCode.isBlank() || startsAt == null) {
            throw new DomainException("A request, room and start time are required");
        }
        lockBooking(requestId, roomCode);
        RequestDto request = requests.findById(requestId)
                .orElseThrow(() -> new NotFoundException("Diagnostic request not found"));
        if (request.status() != RequestStatus.PENDING_APPOINTMENT) {
            throw new BookingRejectedException(Reason.REQUEST_NOT_PENDING, "The request is no longer pending");
        }
        if (patients.findById(request.patientId()).filter(PatientDto::active).isEmpty()) {
            throw new BookingRejectedException(Reason.PATIENT_INACTIVE, "The patient is inactive");
        }
        TestTypeDto type = catalogue.findTestType(request.testTypeCode())
                .filter(testType -> testType.active() && testType.room().equals(roomCode))
                .orElseThrow(() -> new BookingRejectedException(Reason.ROOM_NOT_COMPATIBLE,
                        "The room is not compatible with the request"));
        ZonedDateTime now = clock.instant().atZone(HOSPITAL_ZONE);
        Slot slot = new Slot(roomCode, startsAt, startsAt.plusMinutes(type.durationMinutes()));
        checkSlot(slot, type.durationMinutes(), now);

        INotificationService notificationService = notifications.getObject();
        Appointment appointment = appointments.save(Appointment.book(requestId, request.patientId(),
                type.code(), slot, now.toInstant()));
        try {
            requests.markScheduled(requestId);
        } catch (IllegalStatusTransitionException failure) {
            throw new BookingRejectedException(Reason.REQUEST_NOT_PENDING, "The request is no longer pending");
        }
        String actor = CurrentUser.requireUserId();
        audit.recordInCurrentTransaction(new UserRef(actor, actor, Role.ADMISSIONS), "BOOK",
                "appointment/" + appointment.getId());
        notificationService.notify(request.patientId(), NotificationType.APPOINTMENT_BOOKED,
                "Your " + type.name() + " appointment is booked for " + startsAt + " in room " + roomCode + ".");
        notificationService.scheduleReminder(appointment.getId(), request.patientId(), type.code(), startsAt);
        return new AppointmentDto(appointment.getId(), requestId, request.patientId(), type.code(),
                new SlotDto(roomCode, startsAt, slot.endsAt()), appointment.getBookedAt(),
                appointment.getStatus(), Optional.empty());
    }

    private void checkSlot(Slot slot, int duration, ZonedDateTime now) {
        LocalDateTime start = slot.startsAt();
        LocalDate bookingDate = now.toLocalDate();
        AppointmentPolicyDto policy = configuration.getAppointmentPolicy();
        if (start.isBefore(now.plusHours(policy.minNoticeHours()).toLocalDateTime())
                || start.toLocalDate().isAfter(bookingDate.plusDays(policy.maxHorizonDays()))) {
            throw new BookingRejectedException(Reason.OUTSIDE_BOOKING_WINDOW, "The slot is outside the booking window");
        }
        boolean available = configuration.getRoomSchedule(slot.roomCode(), bookingDate).stream()
                .filter(hours -> hours.weekday() == start.getDayOfWeek())
                .anyMatch(hours -> fitsOpeningHours(slot, hours, duration));
        if (!available) {
            throw new BookingRejectedException(Reason.OUTSIDE_OPENING_HOURS, "The slot is outside the room schedule");
        }
        if (appointments.existsOverlap(slot)) {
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

    /** In this single-process application, acquire both lock stripes in a fixed order and hold them until commit. */
    private void lockBooking(long requestId, String roomCode) {
        int room = Math.floorMod(roomCode.hashCode(), bookingLocks.size());
        int request = Math.floorMod(Long.hashCode(requestId), bookingLocks.size());
        ReentrantLock first = bookingLocks.get(Math.min(room, request));
        ReentrantLock second = bookingLocks.get(Math.max(room, request));
        first.lock();
        second.lock();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                second.unlock();
                first.unlock();
            }
        });
    }

    @PreAuthorize("hasRole('ADMISSIONS')")
    @Transactional(readOnly = true)
    public List<SlotDto> findFreeSlots(String testTypeCode, LocalDate from, LocalDate to) {
        if (from == null || to == null || from.isAfter(to)) {
            throw new InvalidSlotSearchException("Provide a valid date range");
        }
        if (testTypeCode == null || testTypeCode.isBlank()) {
            throw new InvalidSlotSearchException("A test type is required");
        }
        TestTypeDto testType = catalogue.findTestType(testTypeCode)
                .filter(TestTypeDto::active)
                .orElseThrow(() -> new InvalidSlotSearchException("The test type does not exist or is inactive"));

        ZonedDateTime now = clock.instant().atZone(HOSPITAL_ZONE);
        LocalDate bookingDate = now.toLocalDate();
        AppointmentPolicyDto policy = configuration.getAppointmentPolicy();
        LocalDateTime earliestStart = now.plusHours(policy.minNoticeHours()).toLocalDateTime();
        LocalDate lastBookableDay = bookingDate.plusDays(policy.maxHorizonDays());
        LocalDate firstDay = from.isBefore(earliestStart.toLocalDate()) ? earliestStart.toLocalDate() : from;
        LocalDate lastDay = to.isAfter(lastBookableDay) ? lastBookableDay : to;
        if (firstDay.isAfter(lastDay)) {
            return List.of();
        }

        List<OpeningHoursDto> hours = configuration.getRoomSchedule(testType.room(), bookingDate);
        List<SlotDto> freeSlots = new ArrayList<>();
        for (LocalDate day = firstDay; !day.isAfter(lastDay); day = day.plusDays(1)) {
            for (OpeningHoursDto window : hours) {
                if (window.weekday() == day.getDayOfWeek()) {
                    addFreeSlots(freeSlots, testType, day, window, earliestStart);
                }
            }
        }
        freeSlots.sort(Comparator.comparing(SlotDto::startsAt).thenComparing(SlotDto::roomCode));
        return List.copyOf(freeSlots);
    }

    private void addFreeSlots(List<SlotDto> freeSlots, TestTypeDto type, LocalDate day,
                              OpeningHoursDto window, LocalDateTime earliestStart) {
        long duration = type.durationMinutes();
        LocalDateTime lastStart = day.atTime(window.closing()).minusMinutes(duration);
        for (LocalDateTime start = day.atTime(window.opening()); !start.isAfter(lastStart);
             start = start.plusMinutes(duration)) {
            if (!start.isBefore(earliestStart)) {
                Slot slot = new Slot(type.room(), start, start.plusMinutes(duration));
                if (!appointments.existsOverlap(slot)) {
                    freeSlots.add(new SlotDto(slot.roomCode(), slot.startsAt(), slot.endsAt()));
                }
            }
        }
    }
}
