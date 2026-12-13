package es.uclm.sescam.execution.application;

import es.uclm.sescam.audit.api.AuditResult;
import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.common.api.CurrentUser;
import es.uclm.sescam.common.api.ForbiddenOperationException;
import es.uclm.sescam.common.api.NotFoundException;
import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.common.api.UserRef;
import es.uclm.sescam.execution.api.ExecutionData;
import es.uclm.sescam.execution.api.ExecutionDto;
import es.uclm.sescam.execution.api.ExecutionRejectedException;
import es.uclm.sescam.execution.api.IExecutionService;
import es.uclm.sescam.execution.api.IncidentData;
import es.uclm.sescam.execution.api.IncidentDto;
import es.uclm.sescam.execution.api.InvalidExecutionException;
import es.uclm.sescam.execution.domain.Execution;
import es.uclm.sescam.execution.domain.Incident;
import es.uclm.sescam.execution.infrastructure.ExecutionRepository;
import es.uclm.sescam.execution.infrastructure.IncidentRepository;
import es.uclm.sescam.request.api.IRequestService;
import es.uclm.sescam.request.api.IllegalStatusTransitionException;
import es.uclm.sescam.request.api.RequestOwnershipDto;
import es.uclm.sescam.request.api.RequestFilter;
import es.uclm.sescam.request.api.RequestStatus;
import es.uclm.sescam.scheduling.api.AppointmentDto;
import es.uclm.sescam.scheduling.api.AppointmentStatus;
import es.uclm.sescam.scheduling.api.ISchedulingService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import static es.uclm.sescam.execution.api.ExecutionRejectedException.Reason.ALREADY_RECORDED;
import static es.uclm.sescam.execution.api.ExecutionRejectedException.Reason.APPOINTMENT_CANCELLED;
import static es.uclm.sescam.execution.api.ExecutionRejectedException.Reason.APPOINTMENT_NOT_STARTED;
import static es.uclm.sescam.execution.api.ExecutionRejectedException.Reason.REQUEST_NOT_SCHEDULED;

/**
 * CU-10: the physician records how the test of an appointment was performed and its incidents, and reads them back
 * (also CU-09). Every operation checks the physician role again, after the {@code @PreAuthorize} of the controller
 * (D-09), and then that the current user prescribed the request (D-47); a denied access is audited as a
 * {@link AuditResult#FAILURE} in its own transaction, so the rollback of the operation does not remove it.
 *
 * <p>{@code registerExecution} reads the appointment with {@code ISchedulingService.findAppointmentForUpdate} (D-50):
 * its row stays locked until commit, so admissions cannot move or cancel it between the checks and the commit, and
 * an execution is never recorded for an appointment that has just been moved to a later slot.
 *
 * <p>Writes are audited with {@link IAuditService#recordInCurrentTransaction} (D-45): the execution, the change of
 * status of the request and their audit entries commit or roll back together. Reads are audited with
 * {@link IAuditService#record}.
 */
@Service
public class ExecutionService implements IExecutionService {

    static final String CREATE = "CREATE";
    static final String READ = "READ";

    private static final ZoneId HOSPITAL_ZONE = ZoneId.of("Europe/Madrid");

    private final ExecutionRepository executions;
    private final IncidentRepository incidents;
    private final IRequestService requests;
    private final ISchedulingService scheduling;
    private final IAuditService audit;
    private final Clock clock;

    public ExecutionService(ExecutionRepository executions, IncidentRepository incidents, IRequestService requests,
            ISchedulingService scheduling, IAuditService audit, ObjectProvider<Clock> clocks) {
        this.executions = executions;
        this.incidents = incidents;
        this.requests = requests;
        this.scheduling = scheduling;
        this.audit = audit;
        this.clock = clocks.getIfUnique(Clock::systemUTC);
    }

    /**
     * Returns the scheduled requests of the current physician that have a current appointment, ordered by the start
     * of the appointment (step 1 of CU-10). The reads are audited by {@code radio-request} and {@code radio-scheduling}.
     *
     * @return the queue, or an empty list if there is nothing to record
     */
    @Transactional(readOnly = true)
    public List<ScheduledRequestView> listScheduled() {
        UserRef physician = physician();
        return requests.find(new RequestFilter(null, RequestStatus.SCHEDULED, null)).stream()
                .filter(request -> physician.id().equals(request.physicianId()))
                .flatMap(request -> scheduling.findCurrentAppointmentByRequestId(request.id())
                        .map(appointment -> new ScheduledRequestView(request.id(), appointment.id(),
                                request.testTypeCode(), request.patientId(), appointment.slot()))
                        .stream())
                .sorted(Comparator.comparing((ScheduledRequestView view) -> view.slot().startsAt())
                        .thenComparingLong(ScheduledRequestView::requestId))
                .toList();
    }

    @Override
    @Transactional
    public ExecutionDto registerExecution(long appointmentId, ExecutionData data) {
        UserRef physician = physician();
        // Locked until commit (D-50): a move or cancellation of CU-26 / CU-01 waits, or has committed and is seen here.
        AppointmentDto appointment = scheduling.findAppointmentForUpdate(appointmentId)
                .orElseThrow(() -> new NotFoundException("Appointment " + appointmentId + " was not found"));
        RequestOwnershipDto request = requests.findOwnership(appointment.requestId())
                .orElseThrow(() -> new NotFoundException("Request " + appointment.requestId() + " was not found"));
        requireOwner(physician, request, CREATE, resource(request, "execution"));

        // ALREADY_RECORDED first: a repeated submission also finds the request PERFORMED (#182).
        if (executions.existsByAppointmentId(appointmentId)) {
            throw alreadyRecorded();
        }
        if (request.status() != RequestStatus.SCHEDULED) {
            throw new ExecutionRejectedException(REQUEST_NOT_SCHEDULED,
                    "This request is not scheduled, so its execution cannot be recorded.");
        }
        if (appointment.status() == AppointmentStatus.CANCELLED) {
            throw new ExecutionRejectedException(APPOINTMENT_CANCELLED, "This appointment is cancelled.");
        }
        LocalDateTime now = hospitalNow();
        if (appointment.slot().startsAt().isAfter(now)) {
            throw new ExecutionRejectedException(APPOINTMENT_NOT_STARTED, "This appointment has not started yet.");
        }
        validate(data, now);

        Execution execution;
        try {
            execution = executions.saveAndFlush(Execution.record(request.id(), appointmentId, data.actualStart(),
                    data.actualEnd(), data.roomOrEquipment().strip(), strip(data.observations()), physician.id(),
                    clock.instant()));
        } catch (DataIntegrityViolationException concurrentSubmission) {
            // The unique constraint on the appointment: another submission committed first.
            throw alreadyRecorded();
        }
        try {
            requests.markPerformed(request.id());
        } catch (IllegalStatusTransitionException changedMeanwhile) {
            throw new ExecutionRejectedException(REQUEST_NOT_SCHEDULED,
                    "This request is not scheduled, so its execution cannot be recorded.");
        }
        audit.recordInCurrentTransaction(physician, CREATE, resource(request, "execution/" + execution.getId()));
        return toDto(execution);
    }

    @Override
    @Transactional
    public IncidentDto registerIncident(long executionId, IncidentData data) {
        UserRef physician = physician();
        Execution execution = executions.findById(executionId)
                .orElseThrow(() -> new NotFoundException("Execution " + executionId + " was not found"));
        RequestOwnershipDto request = requests.findOwnership(execution.getRequestId())
                .orElseThrow(() -> new NotFoundException("Execution " + executionId + " was not found"));
        requireOwner(physician, request, CREATE, resource(request, "execution/" + executionId + "/incident"));
        validate(data, hospitalNow());

        Incident incident = incidents.saveAndFlush(execution.addIncident(data.type(), data.occurredAt(),
                data.description().strip(), physician.id(), clock.instant()));
        audit.recordInCurrentTransaction(physician, CREATE,
                resource(request, "execution/" + executionId + "/incident/" + incident.getId()));
        return toDto(incident);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ExecutionDto> getExecution(long requestId) {
        UserRef physician = physician();
        RequestOwnershipDto request = requests.findOwnership(requestId)
                .orElseThrow(() -> new NotFoundException("Request " + requestId + " was not found"));
        requireOwner(physician, request, READ, resource(request, "execution"));
        Optional<Execution> execution = executions.findFirstByRequestIdOrderByIdDesc(requestId);
        // Only an execution that is returned is clinical data read; an empty answer is not audited.
        execution.ifPresent(found -> audit.record(physician, READ, resource(request, "execution/" + found.getId())));
        return execution.map(ExecutionService::toDto);
    }

    /**
     * D-58, for CU-03: the day of the actual start, only for a patient and their own request. Added by the iteration 5
     * contracts (#216) for the owner of {@code radio-execution} to confirm.
     */
    @Override
    @Transactional(readOnly = true)
    public Optional<LocalDate> getPerformedOnForPatient(long requestId) {
        if (!CurrentUser.hasRole(Role.PATIENT)) {
            throw new ForbiddenOperationException("The patient role is required");
        }
        String id = CurrentUser.requireUserId();
        UserRef patient = new UserRef(id, id, Role.PATIENT);
        RequestOwnershipDto request = requests.findOwnership(requestId)
                .orElseThrow(() -> new NotFoundException("Request " + requestId + " was not found"));
        if (!id.equals(request.patientId())) {
            audit.record(patient, READ, resource(request, "execution"), AuditResult.FAILURE);
            throw new ForbiddenOperationException("This request belongs to another patient");
        }
        Optional<Execution> execution = executions.findFirstByRequestIdOrderByIdDesc(requestId);
        execution.ifPresent(found -> audit.record(patient, READ, resource(request, "execution/" + found.getId())));
        return execution.map(found -> found.getActualStart().toLocalDate());
    }

    private void requireOwner(UserRef physician, RequestOwnershipDto request, String action, String resource) {
        if (!physician.id().equals(request.physicianId())) {
            audit.record(physician, action, resource, AuditResult.FAILURE);
            throw new ForbiddenOperationException("This request belongs to another physician");
        }
    }

    private static void validate(ExecutionData data, LocalDateTime now) {
        if (data == null || data.actualStart() == null) {
            throw new InvalidExecutionException("actualStart", "Enter the actual start of the test.");
        }
        if (data.actualEnd() == null) {
            throw new InvalidExecutionException("actualEnd", "Enter the actual end of the test.");
        }
        if (data.actualStart().isAfter(now)) {
            throw new InvalidExecutionException("actualStart", "The actual start cannot be in the future.");
        }
        if (data.actualEnd().isAfter(now)) {
            throw new InvalidExecutionException("actualEnd", "The actual end cannot be in the future.");
        }
        if (!data.actualEnd().isAfter(data.actualStart())) {
            throw new InvalidExecutionException("actualEnd", "The actual end must be after the actual start.");
        }
        if (data.roomOrEquipment() == null || data.roomOrEquipment().isBlank()) {
            throw new InvalidExecutionException("roomOrEquipment", "Enter the room or equipment used.");
        }
        if (data.roomOrEquipment().strip().length() > Execution.MAX_ROOM_LENGTH) {
            throw new InvalidExecutionException("roomOrEquipment",
                    "The room or equipment can have at most " + Execution.MAX_ROOM_LENGTH + " characters.");
        }
        if (strip(data.observations()).length() > Execution.MAX_OBSERVATIONS_LENGTH) {
            throw new InvalidExecutionException("observations",
                    "The observations can have at most " + Execution.MAX_OBSERVATIONS_LENGTH + " characters.");
        }
    }

    private static void validate(IncidentData data, LocalDateTime now) {
        if (data == null || data.type() == null) {
            throw new InvalidExecutionException("type", "Choose the type of the incident.");
        }
        if (data.occurredAt() == null) {
            throw new InvalidExecutionException("occurredAt", "Enter when the incident happened.");
        }
        if (data.occurredAt().isAfter(now)) {
            throw new InvalidExecutionException("occurredAt", "The time of the incident cannot be in the future.");
        }
        if (data.description() == null || data.description().isBlank()) {
            throw new InvalidExecutionException("description", "Describe the incident.");
        }
        if (data.description().strip().length() > Incident.MAX_DESCRIPTION_LENGTH) {
            throw new InvalidExecutionException("description",
                    "The description can have at most " + Incident.MAX_DESCRIPTION_LENGTH + " characters.");
        }
    }

    private static UserRef physician() {
        if (!CurrentUser.hasRole(Role.PHYSICIAN)) {
            throw new ForbiddenOperationException("The physician role is required");
        }
        String id = CurrentUser.requireUserId();
        return new UserRef(id, id, Role.PHYSICIAN);
    }

    private static ExecutionRejectedException alreadyRecorded() {
        return new ExecutionRejectedException(ALREADY_RECORDED,
                "The execution of this appointment has already been recorded.");
    }

    private LocalDateTime hospitalNow() {
        return LocalDateTime.ofInstant(clock.instant(), HOSPITAL_ZONE);
    }

    private static String strip(String text) {
        return text == null ? "" : text.strip();
    }

    /** {@code patient/<id>/request/<id>/<tail>}, or {@code request/<id>/<tail>} if that would be too long (D-37). */
    private static String resource(RequestOwnershipDto request, String tail) {
        String suffix = "request/" + request.id() + "/" + tail;
        String path = "patient/" + request.patientId() + "/" + suffix;
        return path.length() <= IAuditService.MAX_RESOURCE_LENGTH ? path : suffix;
    }

    private static ExecutionDto toDto(Execution execution) {
        return new ExecutionDto(execution.getId(), execution.getRequestId(), execution.getAppointmentId(),
                execution.getActualStart(), execution.getActualEnd(), execution.getRoomOrEquipment(),
                execution.getObservations(), execution.getPhysicianId(), execution.getRecordedAt(),
                execution.getIncidents().stream().map(ExecutionService::toDto).toList());
    }

    private static IncidentDto toDto(Incident incident) {
        return new IncidentDto(incident.getId(), incident.getExecution().getId(), incident.getType(),
                incident.getOccurredAt(), incident.getDescription(), incident.getRecordedBy(),
                incident.getRecordedAt());
    }
}
