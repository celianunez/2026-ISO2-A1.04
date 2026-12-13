package es.uclm.sescam.scheduling.application;

import es.uclm.sescam.common.api.CurrentUser;
import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.scheduling.api.AppointmentDto;
import es.uclm.sescam.scheduling.api.AppointmentOwnershipDto;
import es.uclm.sescam.scheduling.api.ChangeRequestDto;
import es.uclm.sescam.scheduling.api.FreedSlotProposalDto;
import es.uclm.sescam.scheduling.api.ISchedulingService;
import es.uclm.sescam.scheduling.api.ReassignmentDto;
import es.uclm.sescam.scheduling.api.SlotDto;
import es.uclm.sescam.scheduling.api.WaitingRequestDto;
import es.uclm.sescam.scheduling.api.WorklistEntryDto;
import es.uclm.sescam.scheduling.api.WorklistFilter;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** Public entry point for booking, patient appointments and admissions changes. */
@Service
public class SchedulingFacade implements ISchedulingService {

    private final SchedulingService booking;
    private final PatientAppointmentService patients;
    private final AdmissionsAppointmentService admissions;
    private final AppointmentLookupService lookups;
    private final DailyWorklistService worklist;

    public SchedulingFacade(SchedulingService booking, PatientAppointmentService patients,
                            AdmissionsAppointmentService admissions, AppointmentLookupService lookups,
                            DailyWorklistService worklist) {
        this.booking = booking;
        this.patients = patients;
        this.admissions = admissions;
        this.lookups = lookups;
        this.worklist = worklist;
    }

    @Override
    @PreAuthorize("hasAnyRole('ADMISSIONS', 'PHYSICIAN')")
    public List<SlotDto> findFreeSlots(String testTypeCode, LocalDate from, LocalDate to) {
        return booking.findFreeSlots(testTypeCode, from, to);
    }

    @Override
    @PreAuthorize("hasRole('ADMISSIONS')")
    public AppointmentDto book(long requestId, String roomCode, LocalDateTime startsAt) {
        return booking.book(requestId, roomCode, startsAt);
    }

    @Override
    @PreAuthorize("hasAnyRole('PATIENT', 'ADMISSIONS')")
    public List<AppointmentDto> getPatientAppointments(String patientId) {
        if (CurrentUser.hasRole(Role.ADMISSIONS)) {
            return admissions.getPatientAppointments(patientId);
        }
        return patients.getPatientAppointments(patientId);
    }

    @Override
    @PreAuthorize("hasRole('PATIENT')")
    public AppointmentDto confirm(long appointmentId) {
        return patients.confirm(appointmentId);
    }

    @Override
    @PreAuthorize("hasAnyRole('PATIENT', 'ADMISSIONS')")
    public AppointmentDto cancel(long appointmentId, String reason) {
        if (CurrentUser.hasRole(Role.ADMISSIONS)) {
            return admissions.cancel(appointmentId, reason);
        }
        return patients.cancel(appointmentId, reason);
    }

    @Override
    @PreAuthorize("hasRole('PATIENT')")
    public ChangeRequestDto requestChange(long appointmentId, String reason) {
        return patients.requestChange(appointmentId, reason);
    }

    @Override
    @PreAuthorize("hasRole('ADMISSIONS')")
    public AppointmentDto reschedule(long appointmentId, String roomCode, LocalDateTime startsAt) {
        return admissions.reschedule(appointmentId, roomCode, startsAt);
    }

    @Override
    @PreAuthorize("hasRole('ADMISSIONS')")
    public List<ChangeRequestDto> getPendingChangeRequests() {
        return admissions.getPendingChangeRequests();
    }

    @Override
    @PreAuthorize("hasRole('ADMISSIONS')")
    public List<WaitingRequestDto> getWaitingList() {
        return admissions.getWaitingList();
    }

    @Override
    @PreAuthorize("hasRole('ADMISSIONS')")
    public List<FreedSlotProposalDto> getFreedSlotProposals() {
        return admissions.getFreedSlotProposals();
    }

    @Override
    @PreAuthorize("hasRole('ADMISSIONS')")
    public AppointmentDto acceptChange(long changeRequestId, String roomCode, LocalDateTime startsAt) {
        return admissions.acceptChange(changeRequestId, roomCode, startsAt);
    }

    @Override
    @PreAuthorize("hasRole('ADMISSIONS')")
    public ChangeRequestDto rejectChange(long changeRequestId, String answer) {
        return admissions.rejectChange(changeRequestId, answer);
    }

    /** Read-only, for other modules under their own authorization (D-49); no {@code @PreAuthorize} on purpose. */
    @Override
    public Optional<AppointmentDto> findCurrentAppointmentByRequestId(long requestId) {
        return lookups.findCurrentByRequestId(requestId);
    }

    /** Read-only, for other modules under their own authorization (D-49); no {@code @PreAuthorize} on purpose. */
    @Override
    public Optional<AppointmentDto> findAppointmentById(long appointmentId) {
        return lookups.findById(appointmentId);
    }

    /** Locks the appointment for the transaction of the caller (D-50); no {@code @PreAuthorize} on purpose (D-49). */
    @Override
    public Optional<AppointmentDto> findAppointmentForUpdate(long appointmentId) {
        return lookups.findForUpdate(appointmentId);
    }

    /** Read-only, for other modules under their own authorization (D-69); no {@code @PreAuthorize} on purpose. */
    @Override
    public Optional<AppointmentOwnershipDto> findAppointmentOwnership(long appointmentId) {
        return lookups.findOwnership(appointmentId);
    }

    /** Read-only, for the patient that owns the appointments; the owner is checked inside (D-69). */
    @Override
    @PreAuthorize("hasRole('PATIENT')")
    public List<AppointmentDto> getPatientAppointmentsInAnyStatus(String patientId) {
        return patients.getPatientAppointmentsInAnyStatus(patientId);
    }

    @Override
    @PreAuthorize("hasRole('ADMISSIONS')")
    public List<WorklistEntryDto> getDailyWorklist(LocalDate date, WorklistFilter filter) {
        return worklist.getDailyWorklist(date, filter);
    }

    @Override
    @PreAuthorize("hasRole('ADMISSIONS')")
    public WorklistEntryDto reassign(long appointmentId, ReassignmentDto target) {
        return worklist.reassign(appointmentId, target);
    }
}
