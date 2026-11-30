package es.uclm.sescam.configuration.web;

import es.uclm.sescam.configuration.api.AppointmentPolicyDto;
import es.uclm.sescam.configuration.api.InvalidParameterException;
import es.uclm.sescam.configuration.api.OpeningHoursDto;
import es.uclm.sescam.configuration.api.PriorityLevelDto;
import es.uclm.sescam.configuration.api.IConfigurationService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/config")
@PreAuthorize("isAuthenticated()")
public class ConfigurationController {

    private final IConfigurationService service;

    public ConfigurationController(IConfigurationService service) {
        this.service = service;
    }

    @GetMapping("/room-schedules/{room}")
    public List<OpeningHoursDto> roomSchedule(@PathVariable String room,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return service.getRoomSchedule(room, date);
    }

    @GetMapping("/appointment-policy")
    public AppointmentPolicyDto appointmentPolicy() {
        return service.getAppointmentPolicy();
    }

    @GetMapping("/priority-levels")
    public List<PriorityLevelDto> priorityLevels() {
        return service.getPriorityLevels();
    }

    @GetMapping("/reminder-lead-time")
    public Map<String, String> reminderLeadTime() {
        return Map.of("value", service.getReminderLeadTime().toString());
    }

    @PutMapping("/room-schedules/{room}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public void updateRoomSchedule(@PathVariable String room, @RequestBody Update<List<OpeningHoursDto>> update) {
        service.updateRoomSchedule(room, update.value(), update.validFrom());
    }

    @PutMapping("/appointment-policy")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public void updateAppointmentPolicy(@RequestBody Update<AppointmentPolicyInput> update) {
        AppointmentPolicyInput value = update.value();
        if (value == null || value.minNoticeHours() == null || value.maxHorizonDays() == null
                || value.cancellationDeadlineHours() == null) {
            throw new InvalidParameterException("All appointment policy values are required");
        }
        service.updateAppointmentPolicy(new AppointmentPolicyDto(value.minNoticeHours(), value.maxHorizonDays(),
                value.cancellationDeadlineHours()), update.validFrom());
    }

    @PutMapping("/priority-levels")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public void updatePriorityLevels(@RequestBody Update<List<PriorityLevelDto>> update) {
        service.updatePriorityLevels(update.value(), update.validFrom());
    }

    @PutMapping("/reminder-lead-time")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public void updateReminderLeadTime(@RequestBody Update<Duration> update) {
        service.updateReminderLeadTime(update.value(), update.validFrom());
    }

    public record Update<T>(T value, LocalDate validFrom) {}

    public record AppointmentPolicyInput(Integer minNoticeHours, Integer maxHorizonDays,
            Integer cancellationDeadlineHours) {}
}
