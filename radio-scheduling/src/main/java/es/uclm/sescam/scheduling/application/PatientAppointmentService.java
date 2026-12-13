package es.uclm.sescam.scheduling.application;

import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.common.api.CurrentUser;
import es.uclm.sescam.common.api.ForbiddenOperationException;
import es.uclm.sescam.common.api.NotFoundException;
import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.common.api.UserRef;
import es.uclm.sescam.configuration.api.IConfigurationService;
import es.uclm.sescam.notification.api.INotificationService;
import es.uclm.sescam.notification.api.NotificationType;
import es.uclm.sescam.request.api.IRequestService;
import es.uclm.sescam.request.api.RequestStatus;
import es.uclm.sescam.scheduling.api.AppointmentChangeRejectedException;
import es.uclm.sescam.scheduling.api.AppointmentDto;
import es.uclm.sescam.scheduling.api.AppointmentStatus;
import es.uclm.sescam.scheduling.api.ChangeRequestDto;
import es.uclm.sescam.scheduling.api.ChangeRequestStatus;
import es.uclm.sescam.scheduling.api.SlotDto;
import es.uclm.sescam.scheduling.domain.Appointment;
import es.uclm.sescam.scheduling.domain.AppointmentChangeRequest;
import es.uclm.sescam.scheduling.domain.Slot;
import es.uclm.sescam.scheduling.infrastructure.AppointmentChangeRequestRepository;
import es.uclm.sescam.scheduling.infrastructure.AppointmentRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import static es.uclm.sescam.scheduling.api.AppointmentChangeRejectedException.Reason.CANCELLATION_DEADLINE_PASSED;
import static es.uclm.sescam.scheduling.api.AppointmentChangeRejectedException.Reason.CANCELLED_APPOINTMENT;
import static es.uclm.sescam.scheduling.api.AppointmentChangeRejectedException.Reason.CHANGE_ALREADY_PENDING;
import static es.uclm.sescam.scheduling.api.AppointmentChangeRejectedException.Reason.PAST_APPOINTMENT;

/** Patient operations of CU-01. The scheduling facade can reuse this service alongside CU-13 and CU-26. */
@Service
public class PatientAppointmentService {

    private static final ZoneId HOSPITAL_ZONE = ZoneId.of("Europe/Madrid");

    private final AppointmentRepository appointments;
    private final AppointmentChangeRequestRepository changes;
    private final IConfigurationService configuration;
    private final IRequestService requests;
    private final INotificationService notifications;
    private final IAuditService audit;
    private final Clock clock;

    public PatientAppointmentService(AppointmentRepository appointments, AppointmentChangeRequestRepository changes,
            IConfigurationService configuration, IRequestService requests, @Lazy INotificationService notifications,
            IAuditService audit, ObjectProvider<Clock> clocks) {
        this.appointments = appointments;
        this.changes = changes;
        this.configuration = configuration;
        this.requests = requests;
        this.notifications = notifications;
        this.audit = audit;
        this.clock = clocks.getIfUnique(Clock::systemUTC);
    }

    @Transactional(readOnly = true)
    public List<AppointmentDto> getPatientAppointments(String patientId) {
        UserRef actor = patient();
        requireOwner(patientId, actor);
        List<Appointment> found = appointments.findByPatientIdAndStatusNotAndStartsAtAfterOrderByStartsAtAscIdAsc(
                actor.id(), AppointmentStatus.CANCELLED, hospitalTime(clock.instant()));
        if (found.isEmpty()) {
            return List.of();
        }

        Map<Long, ChangeRequestStatus> latest = changes.findLatestForAppointments(
                found.stream().map(Appointment::getId).toList()).stream().collect(Collectors.toMap(
                        change -> change.getAppointment().getId(), AppointmentChangeRequest::getStatus));
        return found.stream().map(appointment -> {
            audit.record(actor, "READ", resource(appointment));
            return toDto(appointment, Optional.ofNullable(latest.get(appointment.getId())));
        }).toList();
    }

    /**
     * Every appointment of the patient, in any status (past, future and cancelled), newest first (D-69): the complete
     * list, for the patient to choose the appointment an incident is about (CU-04). Every appointment returned is
     * audited as a {@code READ} of their own data (D-10), as in {@link #getPatientAppointments(String)}.
     */
    @Transactional(readOnly = true)
    public List<AppointmentDto> getPatientAppointmentsInAnyStatus(String patientId) {
        UserRef actor = patient();
        requireOwner(patientId, actor);
        List<Appointment> found = appointments.findByPatientIdOrderByStartsAtDescIdDesc(actor.id());
        if (found.isEmpty()) {
            return List.of();
        }

        Map<Long, ChangeRequestStatus> latest = changes.findLatestForAppointments(
                found.stream().map(Appointment::getId).toList()).stream().collect(Collectors.toMap(
                        change -> change.getAppointment().getId(), AppointmentChangeRequest::getStatus));
        return found.stream().map(appointment -> {
            audit.record(actor, "READ", resource(appointment));
            return toDto(appointment, Optional.ofNullable(latest.get(appointment.getId())));
        }).toList();
    }

    @Transactional
    public AppointmentDto confirm(long id) {
        UserRef actor = patient();
        Appointment appointment = requireOwnedForUpdate(id, actor);
        requireUpcoming(appointment, hospitalTime(clock.instant()));
        if (appointment.getStatus() == AppointmentStatus.CONFIRMED) {
            audit.record(actor, "READ", resource(appointment));
        } else {
            appointment.confirm();
            audit.recordInCurrentTransaction(actor, "CONFIRM", resource(appointment));
        }
        return toDto(appointment, latestChange(appointment).map(AppointmentChangeRequest::getStatus));
    }

    @Transactional
    public AppointmentDto cancel(long id, String reason) {
        UserRef actor = patient();
        Appointment appointment = requireOwnedForUpdate(id, actor);
        Instant now = clock.instant();
        requireUpcoming(appointment, hospitalTime(now));
        Instant deadline = appointment.getSlot().startsAt().atZone(HOSPITAL_ZONE).toInstant()
                .minus(configuration.getAppointmentPolicy().cancellationDeadlineHours(), ChronoUnit.HOURS);
        if (now.isAfter(deadline)) {
            throw new AppointmentChangeRejectedException(CANCELLATION_DEADLINE_PASSED,
                    "The cancellation deadline has passed. Contact admissions.");
        }

        Optional<AppointmentChangeRequest> latest = latestChange(appointment);
        latest.filter(change -> change.getStatus() == ChangeRequestStatus.PENDING)
                .ifPresent(AppointmentChangeRequest::close);
        requests.findById(appointment.getRequestId()).filter(request -> request.status() == RequestStatus.SCHEDULED)
                .ifPresent(request -> requests.markUnscheduled(request.id()));
        appointment.cancel();
        notifications.cancelReminder(id);
        notifications.notify(actor.id(), NotificationType.APPOINTMENT_CANCELLED,
                "Your appointment for " + appointment.getTestTypeCode() + " has been cancelled.");
        audit.recordInCurrentTransaction(actor, "CANCEL", resource(appointment));
        return toDto(appointment, latest.map(AppointmentChangeRequest::getStatus));
    }

    @Transactional
    public ChangeRequestDto requestChange(long id, String reason) {
        UserRef actor = patient();
        Appointment appointment = requireOwnedForUpdate(id, actor);
        Instant now = clock.instant();
        requireUpcoming(appointment, hospitalTime(now));
        if (latestChange(appointment).filter(change -> change.getStatus() == ChangeRequestStatus.PENDING).isPresent()) {
            throw new AppointmentChangeRejectedException(CHANGE_ALREADY_PENDING,
                    "A change request is already pending.");
        }

        AppointmentChangeRequest change = changes.save(new AppointmentChangeRequest(appointment, reason, now));
        audit.recordInCurrentTransaction(actor, "REQUEST_CHANGE", resource(appointment));
        return new ChangeRequestDto(change.getId(), id, appointment.getPatientId(), appointment.getTestTypeCode(),
                toDto(appointment.getSlot()), Optional.ofNullable(change.getReason()), change.getStatus(),
                change.getRequestedAt(), Optional.empty());
    }

    private Appointment requireOwnedForUpdate(long id, UserRef actor) {
        Appointment appointment = appointments.findForUpdate(id)
                .orElseThrow(() -> new NotFoundException("Appointment " + id + " was not found"));
        requireOwner(appointment.getPatientId(), actor);
        return appointment;
    }

    private Optional<AppointmentChangeRequest> latestChange(Appointment appointment) {
        return changes.findFirstByAppointmentIdOrderByIdDesc(appointment.getId());
    }

    private static UserRef patient() {
        if (!CurrentUser.hasRole(Role.PATIENT)) {
            throw new ForbiddenOperationException("The patient role is required");
        }
        String id = CurrentUser.requireUserId();
        return new UserRef(id, id, Role.PATIENT);
    }

    private static void requireOwner(String patientId, UserRef actor) {
        if (!actor.id().equals(patientId)) {
            throw new ForbiddenOperationException("This appointment belongs to another patient");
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

    private static LocalDateTime hospitalTime(Instant instant) {
        return LocalDateTime.ofInstant(instant, HOSPITAL_ZONE);
    }

    private static AppointmentDto toDto(Appointment appointment, Optional<ChangeRequestStatus> latestChange) {
        return new AppointmentDto(appointment.getId(), appointment.getRequestId(), appointment.getPatientId(),
                appointment.getTestTypeCode(), toDto(appointment.getSlot()), appointment.getBookedAt(),
                appointment.getStatus(), latestChange);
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
