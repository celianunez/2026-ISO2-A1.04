package es.uclm.sescam.scheduling.application;

import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.common.api.CurrentUser;
import es.uclm.sescam.common.api.ForbiddenOperationException;
import es.uclm.sescam.common.api.NotFoundException;
import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.common.api.UserRef;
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
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import static es.uclm.sescam.scheduling.api.AppointmentChangeRejectedException.Reason.CANCELLED_APPOINTMENT;
import static es.uclm.sescam.scheduling.api.AppointmentChangeRejectedException.Reason.PAST_APPOINTMENT;

/**
 * Operations of admissions on the agenda (CU-26): the appointments of any patient, the queue of change requests,
 * rejecting a change request and cancelling an appointment. Every operation checks the admissions role again, after
 * the {@code @PreAuthorize} of the controller (D-09).
 *
 * <p>Rescheduling and accepting a change request need the booking rules of CU-13 and come with them.
 */
@Service
public class AdmissionsAppointmentService {

    private static final ZoneId HOSPITAL_ZONE = ZoneId.of("Europe/Madrid");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy 'at' HH:mm");

    private final AppointmentRepository appointments;
    private final AppointmentChangeRequestRepository changes;
    private final IRequestService requests;
    private final INotificationService notifications;
    private final IAuditService audit;
    private final Clock clock;

    public AdmissionsAppointmentService(AppointmentRepository appointments, AppointmentChangeRequestRepository changes,
            IRequestService requests, @Lazy INotificationService notifications, IAuditService audit,
            ObjectProvider<Clock> clocks) {
        this.appointments = appointments;
        this.changes = changes;
        this.requests = requests;
        this.notifications = notifications;
        this.audit = audit;
        this.clock = clocks.getIfUnique(Clock::systemUTC);
    }

    /**
     * Returns the future appointments of a patient that are not cancelled, ordered by start (CU-26 step 1).
     * Every appointment read is audited (D-10).
     *
     * @param patientId identifier of the patient
     * @return the appointments, or an empty list if there are none
     */
    @Transactional(readOnly = true)
    public List<AppointmentDto> getPatientAppointments(String patientId) {
        UserRef actor = admissions();
        List<Appointment> found = appointments.findByPatientIdAndStatusNotAndStartsAtAfterOrderByStartsAtAscIdAsc(
                patientId, AppointmentStatus.CANCELLED, hospitalTime(clock.instant()));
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
     * Returns the change requests waiting for admissions, oldest first, each with the test type and the current slot
     * of its appointment (CU-26 step 1). Every request read is audited (D-10).
     *
     * @return the pending change requests, or an empty list if there are none
     */
    @Transactional(readOnly = true)
    public List<ChangeRequestDto> getPendingChangeRequests() {
        UserRef actor = admissions();
        return changes.findByStatusOldestFirst(ChangeRequestStatus.PENDING).stream().map(change -> {
            audit.record(actor, "READ", resource(change.getAppointment()));
            return toDto(change);
        }).toList();
    }

    /**
     * Rejects a change request (CU-26 A3): the appointment does not change and the patient gets the answer in their
     * inbox, in the same transaction as the audit entry.
     *
     * @param changeRequestId identifier of the change request
     * @param answer          why it is rejected; mandatory
     * @return the change request, in status {@link ChangeRequestStatus#REJECTED}
     * @throws NotFoundException                  if the change request does not exist
     * @throws AppointmentChangeRejectedException if it is not pending or the answer is blank (E3)
     */
    @Transactional
    public ChangeRequestDto rejectChange(long changeRequestId, String answer) {
        UserRef actor = admissions();
        AppointmentChangeRequest change = changes.findForUpdate(changeRequestId)
                .orElseThrow(() -> new NotFoundException("Change request " + changeRequestId + " was not found"));
        change.reject(answer);
        Appointment appointment = change.getAppointment();
        notifications.notify(appointment.getPatientId(), NotificationType.CHANGE_REQUEST_RESOLVED,
                "Your request to change the appointment for " + appointment.getTestTypeCode() + " on "
                        + DATE_TIME.format(appointment.getSlot().startsAt()) + " has been rejected: "
                        + change.getAnswer());
        audit.recordInCurrentTransaction(actor, "REJECT_CHANGE", resource(appointment));
        return toDto(change);
    }

    /**
     * Cancels an appointment for admissions (CU-26 A1). The cancellation deadline of the policy applies only to
     * patients (CU-01). The slot is freed, a pending change request is closed, the request goes back to
     * {@code PENDING_APPOINTMENT} if it was {@code SCHEDULED}, the reminder is cancelled and the patient gets a
     * message with the reason, all in one transaction.
     *
     * @param appointmentId identifier of the appointment
     * @param reason        why it is cancelled; may be empty
     * @return the appointment, in status {@link AppointmentStatus#CANCELLED}
     * @throws NotFoundException                  if the appointment does not exist
     * @throws AppointmentChangeRejectedException if it is in the past or already cancelled (E1)
     */
    @Transactional
    public AppointmentDto cancel(long appointmentId, String reason) {
        UserRef actor = admissions();
        Appointment appointment = appointments.findForUpdate(appointmentId)
                .orElseThrow(() -> new NotFoundException("Appointment " + appointmentId + " was not found"));
        requireUpcoming(appointment, hospitalTime(clock.instant()));

        Optional<AppointmentChangeRequest> latest = changes.findFirstByAppointmentIdOrderByIdDesc(appointmentId);
        latest.filter(change -> change.getStatus() == ChangeRequestStatus.PENDING)
                .ifPresent(AppointmentChangeRequest::close);
        requests.findById(appointment.getRequestId()).filter(request -> request.status() == RequestStatus.SCHEDULED)
                .ifPresent(request -> requests.markUnscheduled(request.id()));
        appointment.cancel();
        notifications.cancelReminder(appointmentId);
        String text = "Admissions has cancelled your appointment for " + appointment.getTestTypeCode() + " on "
                + DATE_TIME.format(appointment.getSlot().startsAt()) + ".";
        if (reason != null && !reason.isBlank()) {
            text += " Reason: " + reason.strip();
        }
        notifications.notify(appointment.getPatientId(), NotificationType.APPOINTMENT_CANCELLED, text);
        audit.recordInCurrentTransaction(actor, "CANCEL", resource(appointment));
        return toDto(appointment, latest.map(AppointmentChangeRequest::getStatus));
    }

    private static UserRef admissions() {
        if (!CurrentUser.hasRole(Role.ADMISSIONS)) {
            throw new ForbiddenOperationException("The admissions role is required");
        }
        String id = CurrentUser.requireUserId();
        return new UserRef(id, id, Role.ADMISSIONS);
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

    private static ChangeRequestDto toDto(AppointmentChangeRequest change) {
        Appointment appointment = change.getAppointment();
        return new ChangeRequestDto(change.getId(), appointment.getId(), appointment.getPatientId(),
                appointment.getTestTypeCode(), toDto(appointment.getSlot()), Optional.ofNullable(change.getReason()),
                change.getStatus(), change.getRequestedAt(), Optional.ofNullable(change.getAnswer()));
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
