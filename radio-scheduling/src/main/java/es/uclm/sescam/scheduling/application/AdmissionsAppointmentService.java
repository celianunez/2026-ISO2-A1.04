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
import es.uclm.sescam.request.api.IRequestService;
import es.uclm.sescam.request.api.RequestDto;
import es.uclm.sescam.request.api.RequestStatus;
import es.uclm.sescam.scheduling.api.AppointmentChangeRejectedException;
import es.uclm.sescam.scheduling.api.AppointmentDto;
import es.uclm.sescam.scheduling.api.AppointmentStatus;
import es.uclm.sescam.scheduling.api.ChangeRequestDto;
import es.uclm.sescam.scheduling.api.ChangeRequestStatus;
import es.uclm.sescam.scheduling.api.FreedSlotProposalDto;
import es.uclm.sescam.scheduling.api.SlotDto;
import es.uclm.sescam.scheduling.api.WaitingRequestDto;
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
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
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
 * <p>Rescheduling and accepting a change request use the same {@link BookingRules} as booking (CU-13): the same
 * locks on the request and the room, and the same checks, so a booking and a move cannot take the same slot.
 *
 * <p>Lock order, the same in every operation: the booking locks (moves only), then the row of the appointment, then
 * the row of its change request. The row of the appointment guards its change requests: every operation that changes
 * one takes it first (here, and the cancellation and change request of the patient in CU-01), so two operations on
 * the same appointment run one after the other and the second one reads what the first one committed.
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
    private final BookingRules bookingRules;
    private final Clock clock;

    public AdmissionsAppointmentService(AppointmentRepository appointments, AppointmentChangeRequestRepository changes,
            IRequestService requests, @Lazy INotificationService notifications, IAuditService audit,
            BookingRules bookingRules, ObjectProvider<Clock> clocks) {
        this.appointments = appointments;
        this.changes = changes;
        this.requests = requests;
        this.notifications = notifications;
        this.audit = audit;
        this.bookingRules = bookingRules;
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

    /** Returns the requests in the priority order supplied and audited by the request module. */
    @Transactional(readOnly = true)
    public List<WaitingRequestDto> getWaitingList() {
        admissions();
        ZonedDateTime now = clock.instant().atZone(HOSPITAL_ZONE);
        return requests.getPendingForScheduling().stream()
                .map(request -> new WaitingRequestDto(request,
                        Math.max(0, ChronoUnit.DAYS.between(request.createdAt().atZone(HOSPITAL_ZONE), now))))
                .toList();
    }

    /** Computes suggestions for free cancellation slots. Booking rechecks availability when admissions confirms. */
    @Transactional(readOnly = true)
    public List<FreedSlotProposalDto> getFreedSlotProposals() {
        UserRef actor = admissions();
        List<Appointment> cancelled = appointments.findByStatusAndStartsAtAfterOrderByStartsAtAscIdAsc(
                AppointmentStatus.CANCELLED, hospitalTime(clock.instant()));
        if (cancelled.isEmpty()) {
            return List.of();
        }
        cancelled.forEach(appointment -> audit.record(actor, "READ", resource(appointment)));
        Map<String, RequestDto> firstByTestType = requests.getPendingForScheduling().stream()
                .collect(Collectors.toMap(RequestDto::testTypeCode, request -> request, (first, next) -> first));
        return cancelled.stream()
                .filter(appointment -> firstByTestType.containsKey(appointment.getTestTypeCode()))
                .filter(appointment -> !appointments.existsOverlap(appointment.getSlot()))
                .map(appointment -> new FreedSlotProposalDto(toDto(appointment.getSlot()),
                        appointment.getTestTypeCode(), firstByTestType.get(appointment.getTestTypeCode())))
                .distinct()
                .toList();
    }

    /** The request module validates, stores and audits the priority change in its transaction. */
    public RequestDto changePriority(long requestId, String priority, String justification) {
        admissions();
        return requests.changePriority(requestId, priority, justification);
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
        long appointmentId = changes.findAppointmentIdById(changeRequestId)
                .orElseThrow(() -> new NotFoundException("Change request " + changeRequestId + " was not found"));
        Appointment appointment = appointments.findForUpdate(appointmentId)
                .orElseThrow(() -> new NotFoundException("Change request " + changeRequestId + " was not found"));
        AppointmentChangeRequest change = changes.findForUpdate(changeRequestId)
                .orElseThrow(() -> new NotFoundException("Change request " + changeRequestId + " was not found"));
        change.reject(answer);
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

    /**
     * Moves an appointment to another slot (CU-26 main flow), with the rules of booking. A pending change request of
     * the appointment is closed: admissions moved it without answering it. The reminder is replaced and the patient
     * gets a message, in one transaction with the audit entry. The request stays {@code SCHEDULED}.
     *
     * @param appointmentId identifier of the appointment
     * @param roomCode      room of the new slot
     * @param startsAt      start of the new slot, in hospital time
     * @return the appointment with its new slot, in status {@link AppointmentStatus#BOOKED}
     * @throws NotFoundException                  if the appointment does not exist
     * @throws AppointmentChangeRejectedException if it is in the past or cancelled (E1)
     * @throws es.uclm.sescam.scheduling.api.BookingRejectedException if the new slot breaks a rule of CU-13 (E2)
     */
    @Transactional
    public AppointmentDto reschedule(long appointmentId, String roomCode, LocalDateTime startsAt) {
        UserRef actor = admissions();
        Appointment appointment = lockForMove(appointmentId, roomCode, startsAt);
        Optional<AppointmentChangeRequest> pending = changes.findFirstByAppointmentIdOrderByIdDesc(appointmentId)
                .filter(change -> change.getStatus() == ChangeRequestStatus.PENDING);
        TestTypeDto type = move(appointment, roomCode, startsAt);
        pending.ifPresent(AppointmentChangeRequest::close);
        notifications.notify(appointment.getPatientId(), NotificationType.APPOINTMENT_RESCHEDULED,
                "Your appointment for " + type.name() + " has been moved to "
                        + DATE_TIME.format(appointment.getSlot().startsAt()) + ", room "
                        + appointment.getSlot().roomCode() + ".");
        audit.recordInCurrentTransaction(actor, "RESCHEDULE", resource(appointment));
        return toDto(appointment, pending.map(AppointmentChangeRequest::getStatus)
                .or(() -> latestStatus(appointmentId)));
    }

    /**
     * Accepts a change request by moving its appointment to a new slot (CU-26 A2): the same effects as
     * {@link #reschedule}, and the request becomes {@link ChangeRequestStatus#ACCEPTED}.
     *
     * @param changeRequestId identifier of the change request
     * @param roomCode        room of the new slot
     * @param startsAt        start of the new slot, in hospital time
     * @return the appointment with its new slot
     * @throws NotFoundException                  if the change request does not exist
     * @throws AppointmentChangeRejectedException if it is not pending (E3), or its appointment has already started
     * @throws es.uclm.sescam.scheduling.api.BookingRejectedException if the new slot breaks a rule of CU-13 (E2)
     */
    @Transactional
    public AppointmentDto acceptChange(long changeRequestId, String roomCode, LocalDateTime startsAt) {
        UserRef actor = admissions();
        long appointmentId = changes.findAppointmentIdById(changeRequestId)
                .orElseThrow(() -> new NotFoundException("Change request " + changeRequestId + " was not found"));
        Appointment appointment = lockForMove(appointmentId, roomCode, startsAt);
        AppointmentChangeRequest change = changes.findForUpdate(changeRequestId)
                .orElseThrow(() -> new NotFoundException("Change request " + changeRequestId + " was not found"));
        change.requirePending();
        TestTypeDto type = move(appointment, roomCode, startsAt);
        change.accept();
        notifications.notify(appointment.getPatientId(), NotificationType.CHANGE_REQUEST_RESOLVED,
                "Your request to change the appointment for " + type.name() + " has been accepted. New date: "
                        + DATE_TIME.format(appointment.getSlot().startsAt()) + ", room "
                        + appointment.getSlot().roomCode() + ".");
        audit.recordInCurrentTransaction(actor, "ACCEPT_CHANGE", resource(appointment));
        return toDto(appointment, Optional.of(change.getStatus()));
    }

    /**
     * Takes the booking locks of the request and the new room (the same as {@code book}), then the row of the
     * appointment. The in-memory locks always come first, so a move cannot deadlock with a booking or with a
     * cancellation of the patient, which only locks the row.
     *
     * <p>Before the locks only identifiers are read, never the entities: an entity already in the persistence context
     * would be returned as it was, not as the cancellation or decision that held the lock left it, and the move would
     * end in an optimistic locking failure instead of {@code CANCELLED_APPOINTMENT} or {@code CHANGE_NOT_PENDING}.
     */
    private Appointment lockForMove(long appointmentId, String roomCode, LocalDateTime startsAt) {
        if (roomCode == null || roomCode.isBlank() || startsAt == null) {
            throw new DomainException("A room and a start time are required");
        }
        long requestId = appointments.findRequestIdById(appointmentId)
                .orElseThrow(() -> new NotFoundException("Appointment " + appointmentId + " was not found"));
        bookingRules.lock(requestId, roomCode);
        return appointments.findForUpdate(appointmentId)
                .orElseThrow(() -> new NotFoundException("Appointment " + appointmentId + " was not found"));
    }

    /** Checks the new slot with the booking rules, excluding the appointment itself, and moves it there. */
    private TestTypeDto move(Appointment appointment, String roomCode, LocalDateTime startsAt) {
        ZonedDateTime now = clock.instant().atZone(HOSPITAL_ZONE);
        requireUpcoming(appointment, now.toLocalDateTime());
        TestTypeDto type = bookingRules.requireCompatibleTestType(appointment.getTestTypeCode(), roomCode);
        Slot slot = new Slot(roomCode, startsAt, startsAt.plusMinutes(type.durationMinutes()));
        bookingRules.check(slot, type.durationMinutes(), now, appointment.getId());
        appointment.moveTo(slot, now.toInstant());
        notifications.scheduleReminder(appointment.getId(), appointment.getPatientId(), appointment.getTestTypeCode(),
                startsAt);
        return type;
    }

    private Optional<ChangeRequestStatus> latestStatus(long appointmentId) {
        return changes.findFirstByAppointmentIdOrderByIdDesc(appointmentId).map(AppointmentChangeRequest::getStatus);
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
