package es.uclm.sescam.scheduling.web;

import es.uclm.sescam.request.api.RequestDto;
import es.uclm.sescam.scheduling.api.AppointmentDto;
import es.uclm.sescam.scheduling.api.ChangeRequestDto;
import es.uclm.sescam.scheduling.api.FreedSlotProposalDto;
import es.uclm.sescam.scheduling.api.WaitingRequestDto;
import es.uclm.sescam.scheduling.application.AdmissionsAppointmentService;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;

/**
 * REST access of admissions to the agenda (CU-26). Only admissions reaches it ({@code @PreAuthorize}, E4, D-09); the
 * service checks the role again. The patient endpoints of CU-01 stay in {@link PatientAppointmentsController}.
 */
@RestController
@RequestMapping("/api/appointments/admissions")
@PreAuthorize("hasRole('ADMISSIONS')")
public class AdmissionsAppointmentsController {

    private final AdmissionsAppointmentService appointments;

    public AdmissionsAppointmentsController(AdmissionsAppointmentService appointments) {
        this.appointments = appointments;
    }

    /** The future appointments of a patient that are not cancelled. */
    @GetMapping
    public List<AppointmentDto> patientAppointments(@RequestParam("patientId") String patientId) {
        return appointments.getPatientAppointments(patientId);
    }

    /** The change requests waiting for admissions, oldest first. */
    @GetMapping("/change-requests")
    public List<ChangeRequestDto> pendingChangeRequests() {
        return appointments.getPendingChangeRequests();
    }

    /** The waiting list ordered by priority, seniority and request id. */
    @GetMapping("/waiting-list")
    public List<WaitingRequestDto> waitingList() {
        return appointments.getWaitingList();
    }

    /** The current proposals for slots freed by cancellations. */
    @GetMapping("/waiting-list/proposals")
    public List<FreedSlotProposalDto> freedSlotProposals() {
        return appointments.getFreedSlotProposals();
    }

    /** Changes a waiting request's priority with a mandatory justification. */
    @PutMapping("/waiting-list/{id}/priority")
    public RequestDto changePriority(@PathVariable("id") long id, @RequestBody PriorityBody body) {
        try {
            return appointments.changePriority(id, body.priority(), body.justification());
        } catch (OptimisticLockingFailureException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The request was updated concurrently", exception);
        }
    }

    /** Rejects a change request with an answer for the patient. */
    @PostMapping("/change-requests/{id}/reject")
    public ChangeRequestDto rejectChange(@PathVariable("id") long id,
            @RequestBody(required = false) AnswerBody body) {
        return appointments.rejectChange(id, body == null ? null : body.answer());
    }

    /** Cancels an appointment; the reason, if any, is sent to the patient. */
    @PostMapping("/{id}/cancel")
    public AppointmentDto cancel(@PathVariable("id") long id,
            @RequestBody(required = false) PatientAppointmentsController.ReasonBody body) {
        return appointments.cancel(id, body == null ? null : body.reason());
    }

    /** Moves an appointment to another slot, with the rules of booking. */
    @PostMapping("/{id}/reschedule")
    public AppointmentDto reschedule(@PathVariable("id") long id, @RequestBody(required = false) SlotBody body) {
        return appointments.reschedule(id, body == null ? null : body.roomCode(), body == null ? null : body.startsAt());
    }

    /** Accepts a change request by moving its appointment to the slot chosen by admissions. */
    @PostMapping("/change-requests/{id}/accept")
    public AppointmentDto acceptChange(@PathVariable("id") long id, @RequestBody(required = false) SlotBody body) {
        return appointments.acceptChange(id, body == null ? null : body.roomCode(),
                body == null ? null : body.startsAt());
    }

    /** Body of a move: the room and the start of the new slot, in hospital time. */
    public record SlotBody(String roomCode, LocalDateTime startsAt) {
    }

    /** Body of a rejection. */
    public record AnswerBody(String answer) {
    }

    /** A configured priority code and the reason for the change. */
    public record PriorityBody(String priority, String justification) {
    }
}
