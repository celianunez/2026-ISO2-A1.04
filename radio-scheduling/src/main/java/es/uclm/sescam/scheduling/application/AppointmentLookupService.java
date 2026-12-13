package es.uclm.sescam.scheduling.application;

import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.common.api.CurrentUser;
import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.common.api.UserRef;
import es.uclm.sescam.scheduling.api.AppointmentDto;
import es.uclm.sescam.scheduling.api.AppointmentOwnershipDto;
import es.uclm.sescam.scheduling.api.AppointmentStatus;
import es.uclm.sescam.scheduling.api.SlotDto;
import es.uclm.sescam.scheduling.domain.Appointment;
import es.uclm.sescam.scheduling.domain.AppointmentChangeRequest;
import es.uclm.sescam.scheduling.infrastructure.AppointmentChangeRequestRepository;
import es.uclm.sescam.scheduling.infrastructure.AppointmentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Read-only lookups of an appointment for other modules (D-49), for example CU-10 before recording an execution.
 * Not exposed over REST: the caller checks its own permissions. Every appointment returned is audited as a
 * {@code READ} (D-10), with the same resource as the other operations of this module.
 */
@Service
@Transactional(readOnly = true)
public class AppointmentLookupService {

    private static final List<Role> ROLE_PREFERENCE = List.of(Role.PHYSICIAN, Role.ADMISSIONS, Role.ADMINISTRATOR,
            Role.PATIENT);

    private final AppointmentRepository appointments;
    private final AppointmentChangeRequestRepository changes;
    private final IAuditService audit;

    public AppointmentLookupService(AppointmentRepository appointments, AppointmentChangeRequestRepository changes,
            IAuditService audit) {
        this.appointments = appointments;
        this.changes = changes;
        this.audit = audit;
    }

    /** The appointment of the request that is not cancelled, if any. */
    public Optional<AppointmentDto> findCurrentByRequestId(long requestId) {
        return appointments.findFirstByRequestIdAndStatusNotOrderByIdDesc(requestId, AppointmentStatus.CANCELLED)
                .map(this::audited);
    }

    /** An appointment in any status, also cancelled. */
    public Optional<AppointmentDto> findById(long appointmentId) {
        return appointments.findById(appointmentId).map(this::audited);
    }

    /**
     * An appointment in any status, with its row locked until the transaction of the caller ends (D-50). Mandatory
     * transaction: without one the lock would be released at once.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<AppointmentDto> findForUpdate(long appointmentId) {
        return appointments.findForUpdate(appointmentId).map(this::audited);
    }

    /**
     * The owner of an appointment, without clinical data and without auditing (D-69, as D-67 for the requests): the
     * caller checks the access and records it, so a denied access leaves no successful read of another patient's
     * appointment in the log.
     */
    public Optional<AppointmentOwnershipDto> findOwnership(long appointmentId) {
        return appointments.findById(appointmentId)
                .map(appointment -> new AppointmentOwnershipDto(appointment.getId(), appointment.getPatientId(),
                        appointment.getStatus()));
    }

    private AppointmentDto audited(Appointment appointment) {
        audit.record(readerOrNull(), "READ", resource(appointment));
        return new AppointmentDto(appointment.getId(), appointment.getRequestId(), appointment.getPatientId(),
                appointment.getTestTypeCode(),
                new SlotDto(appointment.getSlot().roomCode(), appointment.getSlot().startsAt(),
                        appointment.getSlot().endsAt()),
                appointment.getBookedAt(), appointment.getStatus(),
                changes.findFirstByAppointmentIdOrderByIdDesc(appointment.getId())
                        .map(AppointmentChangeRequest::getStatus));
    }

    /** The authenticated user, or {@code null} when a module reads without a session (recorded without a user). */
    private static UserRef readerOrNull() {
        return CurrentUser.findUserId().map(id -> {
            Set<Role> roles = CurrentUser.findRoles();
            Role role = ROLE_PREFERENCE.stream().filter(roles::contains).findFirst().orElse(null);
            return new UserRef(id, id, role);
        }).orElse(null);
    }

    private static String resource(Appointment appointment) {
        String suffix = "appointment/" + appointment.getId();
        String path = "patient/" + appointment.getPatientId() + "/" + suffix;
        return path.length() <= IAuditService.MAX_RESOURCE_LENGTH ? path : suffix;
    }
}
