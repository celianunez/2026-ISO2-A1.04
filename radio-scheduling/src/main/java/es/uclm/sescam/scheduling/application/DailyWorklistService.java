package es.uclm.sescam.scheduling.application;

import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.catalogue.api.TestTypeDto;
import es.uclm.sescam.common.api.CurrentUser;
import es.uclm.sescam.common.api.DomainException;
import es.uclm.sescam.common.api.ForbiddenOperationException;
import es.uclm.sescam.common.api.NotFoundException;
import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.common.api.UserRef;
import es.uclm.sescam.notification.api.INotificationService;
import es.uclm.sescam.notification.api.NotificationType;
import es.uclm.sescam.scheduling.api.AppointmentChangeRejectedException;
import es.uclm.sescam.scheduling.api.AppointmentDto;
import es.uclm.sescam.scheduling.api.AppointmentStatus;
import es.uclm.sescam.scheduling.api.ReassignmentDto;
import es.uclm.sescam.scheduling.api.SlotDto;
import es.uclm.sescam.scheduling.api.WorklistEntryDto;
import es.uclm.sescam.scheduling.api.WorklistFilter;
import es.uclm.sescam.scheduling.domain.Appointment;
import es.uclm.sescam.scheduling.domain.Slot;
import es.uclm.sescam.scheduling.infrastructure.AppointmentRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;

import static es.uclm.sescam.scheduling.api.AppointmentChangeRejectedException.Reason.CANCELLED_APPOINTMENT;
import static es.uclm.sescam.scheduling.api.AppointmentChangeRejectedException.Reason.PAST_APPOINTMENT;

/**
 * Daily worklist of admissions (CU-14): the appointments of a day in time order, with the optional professional
 * (D-52), and the reassignment of one appointment to another room or professional.
 *
 * <p>The query returns the appointments as they are at the moment of the call, cancelled ones included, so that
 * <i>Refresh</i> shows the cancellations made since the list was loaded (A2). Reassigning a cancelled appointment is
 * still rejected. The client groups the rows by room and professional.
 *
 * <p>A reassignment keeps the time of the appointment. When the room changes, the same booking rules as
 * {@link SchedulingService} apply (compatible room, opening hours and no overlap), with the same locks, and the patient
 * gets an inbox message; the booking window is not checked again because the appointment is already booked. When only
 * the professional changes, no notice is needed because it is internal to the hospital. Every read and change is
 * audited (D-10).
 */
@Service
public class DailyWorklistService {

    private static final ZoneId HOSPITAL_ZONE = ZoneId.of("Europe/Madrid");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy 'at' HH:mm");
    private static final int MAX_PROFESSIONAL_LENGTH = 192;

    private final AppointmentRepository appointments;
    private final INotificationService notifications;
    private final IAuditService audit;
    private final BookingRules bookingRules;
    private final Clock clock;

    public DailyWorklistService(AppointmentRepository appointments, @Lazy INotificationService notifications,
            IAuditService audit, BookingRules bookingRules, ObjectProvider<Clock> clocks) {
        this.appointments = appointments;
        this.notifications = notifications;
        this.audit = audit;
        this.bookingRules = bookingRules;
        this.clock = clocks.getIfUnique(Clock::systemUTC);
    }

    /**
     * Returns the appointments of a day in time order, cancelled ones included with their status (CU-14 step 2, A2).
     *
     * @param date   the day
     * @param filter room or equipment and professional; {@code null} or blank fields mean no filter
     * @return the appointments of the day with their professional, or an empty list if there are none (A1)
     * @throws DomainException if the date is missing
     */
    @Transactional(readOnly = true)
    public List<WorklistEntryDto> getDailyWorklist(LocalDate date, WorklistFilter filter) {
        UserRef actor = admissions();
        if (date == null) {
            throw new DomainException("A date is required");
        }
        WorklistFilter effective = filter == null ? WorklistFilter.all() : filter;
        String room = clean(effective.roomCode());
        String professional = clean(effective.professionalId());
        LocalDateTime from = date.atStartOfDay();
        LocalDateTime to = date.plusDays(1).atStartOfDay();
        return appointments.findByStartsAtGreaterThanEqualAndStartsAtLessThanOrderByStartsAtAscIdAsc(from, to).stream()
                .filter(appointment -> room == null || room.equals(appointment.getSlot().roomCode()))
                .filter(appointment -> professional == null || professional.equals(appointment.getProfessionalId()))
                .map(appointment -> {
                    audit.record(actor, "READ", resource(appointment));
                    return toEntry(appointment);
                })
                .toList();
    }

    /**
     * Moves an appointment to another compatible room or assigns it a professional, at the same time (CU-14 step 4).
     * The target room takes the booking locks, so it cannot overlap another appointment; the change is audited and,
     * when the room changes, the patient gets an inbox message, in the same transaction.
     *
     * @param appointmentId identifier of the appointment
     * @param target        the new room, the professional, or both
     * @return the appointment with its new room and professional
     * @throws NotFoundException                  if the appointment does not exist
     * @throws AppointmentChangeRejectedException if it is cancelled or has already started (E2)
     * @throws es.uclm.sescam.scheduling.api.BookingRejectedException if the room is not compatible, is closed at that
     *                                                                 time or is busy (E1)
     */
    @Transactional
    public WorklistEntryDto reassign(long appointmentId, ReassignmentDto target) {
        UserRef actor = admissions();
        String room = clean(target == null ? null : target.roomCode());
        String professional = clean(target == null ? null : target.professionalId());
        requireTarget(room, professional);
        long requestId = appointments.findRequestIdById(appointmentId)
                .orElseThrow(() -> new NotFoundException("Appointment " + appointmentId + " was not found"));
        String currentRoom = appointments.findRoomCodeById(appointmentId)
                .orElseThrow(() -> new NotFoundException("Appointment " + appointmentId + " was not found"));
        bookingRules.lock(requestId, room == null ? currentRoom : room);
        Appointment appointment = appointments.findForUpdate(appointmentId)
                .orElseThrow(() -> new NotFoundException("Appointment " + appointmentId + " was not found"));
        ZonedDateTime now = clock.instant().atZone(HOSPITAL_ZONE);
        requireUpcoming(appointment, now.toLocalDateTime());

        if (room != null && !room.equals(appointment.getSlot().roomCode())) {
            moveToRoom(appointment, room, now);
        }
        if (professional != null) {
            appointment.assignProfessional(professional);
        }
        audit.recordInCurrentTransaction(actor, "REASSIGN", resource(appointment));
        return toEntry(appointment);
    }

    private void moveToRoom(Appointment appointment, String room, ZonedDateTime now) {
        TestTypeDto type = bookingRules.requireCompatibleTestType(appointment.getTestTypeCode(), room);
        LocalDateTime startsAt = appointment.getSlot().startsAt();
        Slot slot = new Slot(room, startsAt, startsAt.plusMinutes(type.durationMinutes()));
        bookingRules.checkRoomChange(slot, type.durationMinutes(), now, appointment.getId());
        appointment.reassignRoom(room);
        notifications.notify(appointment.getPatientId(), NotificationType.APPOINTMENT_RESCHEDULED,
                "Your appointment for " + type.name() + " on " + DATE_TIME.format(startsAt)
                        + " has been moved to room " + room + ".");
    }

    private static void requireTarget(String room, String professional) {
        if (room == null && professional == null) {
            throw new DomainException("A room or a professional is required");
        }
        if (room != null && room.length() > 64) {
            throw new DomainException("The room code must not exceed 64 characters");
        }
        if (professional != null && professional.length() > MAX_PROFESSIONAL_LENGTH) {
            throw new DomainException("The professional identifier must not exceed " + MAX_PROFESSIONAL_LENGTH
                    + " characters");
        }
    }

    private static void requireUpcoming(Appointment appointment, LocalDateTime now) {
        if (appointment.getStatus() == AppointmentStatus.CANCELLED) {
            throw new AppointmentChangeRejectedException(CANCELLED_APPOINTMENT, "This appointment is cancelled.");
        }
        if (!appointment.getSlot().startsAt().isAfter(now)) {
            throw new AppointmentChangeRejectedException(PAST_APPOINTMENT, "This appointment has already started.");
        }
    }

    private static UserRef admissions() {
        if (!CurrentUser.hasRole(Role.ADMISSIONS)) {
            throw new ForbiddenOperationException("The admissions role is required");
        }
        String id = CurrentUser.requireUserId();
        return new UserRef(id, id, Role.ADMISSIONS);
    }

    private static String clean(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static WorklistEntryDto toEntry(Appointment appointment) {
        return new WorklistEntryDto(toDto(appointment), Optional.ofNullable(appointment.getProfessionalId()));
    }

    private static AppointmentDto toDto(Appointment appointment) {
        return new AppointmentDto(appointment.getId(), appointment.getRequestId(), appointment.getPatientId(),
                appointment.getTestTypeCode(), toDto(appointment.getSlot()), appointment.getBookedAt(),
                appointment.getStatus(), Optional.empty());
    }

    private static SlotDto toDto(Slot slot) {
        return new SlotDto(slot.roomCode(), slot.startsAt(), slot.endsAt());
    }

    private static String resource(Appointment appointment) {
        String suffix = "appointment/" + appointment.getId();
        String path = "patient/" + appointment.getPatientId() + "/" + suffix;
        return path.length() <= IAuditService.MAX_RESOURCE_LENGTH ? path : suffix;
    }
}
