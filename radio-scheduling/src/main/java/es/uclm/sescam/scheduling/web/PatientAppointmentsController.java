package es.uclm.sescam.scheduling.web;

import es.uclm.sescam.common.api.CurrentUser;
import es.uclm.sescam.scheduling.api.AppointmentDto;
import es.uclm.sescam.scheduling.api.ChangeRequestDto;
import es.uclm.sescam.scheduling.application.PatientAppointmentService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/appointments")
@PreAuthorize("hasRole('PATIENT')")
public class PatientAppointmentsController {

    private final PatientAppointmentService appointments;

    public PatientAppointmentsController(PatientAppointmentService appointments) {
        this.appointments = appointments;
    }

    @GetMapping("/mine")
    public List<AppointmentDto> listMine() {
        return appointments.getPatientAppointments(CurrentUser.requireUserId());
    }

    @PostMapping("/{id}/confirm")
    public AppointmentDto confirm(@PathVariable("id") long id) {
        return appointments.confirm(id);
    }

    @PostMapping("/{id}/cancel")
    public AppointmentDto cancel(@PathVariable("id") long id, @RequestBody(required = false) ReasonBody body) {
        return appointments.cancel(id, body == null ? null : body.reason());
    }

    @PostMapping("/{id}/request-change")
    public ChangeRequestDto requestChange(@PathVariable("id") long id, @RequestBody(required = false) ReasonBody body) {
        return appointments.requestChange(id, body == null ? null : body.reason());
    }

    public record ReasonBody(String reason) {
    }
}
