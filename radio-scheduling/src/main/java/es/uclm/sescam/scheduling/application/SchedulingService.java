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

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

@Service
public class SchedulingService {

    private static final ZoneId HOSPITAL_ZONE = ZoneId.of("Europe/Madrid");
    private static final DateTimeFormatter NOTICE_DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/uuuu HH:mm");

    private final AppointmentRepository appointments;
    private final ICatalogueService catalogue;
    private final IConfigurationService configuration;
    private final IRequestService requests;
    private final IPatientService patients;
    private final INotificationService notifications;
    private final IAuditService audit;
    private final Clock clock;
    private final BookingRules bookingRules;

    public SchedulingService(AppointmentRepository appointments, ICatalogueService catalogue,
                             IConfigurationService configuration, IRequestService requests, IPatientService patients,
                             INotificationService notifications, IAuditService audit,
                             ObjectProvider<Clock> clocks, BookingRules bookingRules) {
        this.appointments = appointments;
        this.catalogue = catalogue;
        this.configuration = configuration;
        this.requests = requests;
        this.patients = patients;
        this.notifications = notifications;
        this.audit = audit;
        this.clock = clocks.getIfUnique(Clock::systemUTC);
        this.bookingRules = bookingRules;
    }

    @PreAuthorize("hasRole('ADMISSIONS')")
    @Transactional
    public AppointmentDto book(long requestId, String roomCode, LocalDateTime startsAt) {
        if (requestId <= 0 || roomCode == null || roomCode.isBlank() || startsAt == null) {
            throw new DomainException("A request, room and start time are required");
        }
        bookingRules.lock(requestId, roomCode);
        RequestDto request = requests.findById(requestId)
                .orElseThrow(() -> new NotFoundException("Diagnostic request not found"));
        if (request.status() != RequestStatus.PENDING_APPOINTMENT) {
            throw new BookingRejectedException(Reason.REQUEST_NOT_PENDING, "The request is no longer pending");
        }
        if (patients.findById(request.patientId()).filter(PatientDto::active).isEmpty()) {
            throw new BookingRejectedException(Reason.PATIENT_INACTIVE, "The patient is inactive");
        }
        TestTypeDto type = bookingRules.requireCompatibleTestType(request.testTypeCode(), roomCode);
        ZonedDateTime now = clock.instant().atZone(HOSPITAL_ZONE);
        Slot slot = new Slot(roomCode, startsAt, startsAt.plusMinutes(type.durationMinutes()));
        bookingRules.check(slot, type.durationMinutes(), now);

        Appointment appointment = appointments.save(Appointment.book(requestId, request.patientId(),
                type.code(), slot, now.toInstant()));
        try {
            requests.markScheduled(requestId);
        } catch (IllegalStatusTransitionException failure) {
            throw new BookingRejectedException(Reason.REQUEST_NOT_PENDING, "The request is no longer pending");
        }
        String actor = CurrentUser.requireUserId();
        audit.recordInCurrentTransaction(new UserRef(actor, actor, Role.ADMISSIONS), "BOOK",
                bookingResource(appointment));
        notifications.notify(request.patientId(), NotificationType.APPOINTMENT_BOOKED,
                "Your " + type.name() + " appointment is booked for " + startsAt.format(NOTICE_DATE_TIME)
                        + " in room " + roomCode + ".");
        notifications.scheduleReminder(appointment.getId(), request.patientId(), type.code(), startsAt);
        return new AppointmentDto(appointment.getId(), requestId, request.patientId(), type.code(),
                new SlotDto(roomCode, startsAt, slot.endsAt()), appointment.getBookedAt(),
                appointment.getStatus(), Optional.empty());
    }

    private static String bookingResource(Appointment appointment) {
        String patient = "patient/" + appointment.getPatientId();
        String path = patient + "/appointment/" + appointment.getId();
        // Keep the patient filter usable even when the full path exceeds the audit resource limit.
        return path.length() <= IAuditService.MAX_RESOURCE_LENGTH ? path : patient;
    }

    @PreAuthorize("hasAnyRole('ADMISSIONS', 'PHYSICIAN')")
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
