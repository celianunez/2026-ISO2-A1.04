package es.uclm.sescam.scheduling.web;

import es.uclm.sescam.notification.api.INotificationService;
import es.uclm.sescam.scheduling.api.AppointmentDto;
import es.uclm.sescam.scheduling.api.BookingRejectedException;
import es.uclm.sescam.scheduling.api.SlotDto;
import es.uclm.sescam.scheduling.application.SchedulingService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/appointments")
public class SchedulingController {

    private final SchedulingService scheduling;
    private final ObjectProvider<INotificationService> notifications;

    public SchedulingController(SchedulingService scheduling, ObjectProvider<INotificationService> notifications) {
        this.scheduling = scheduling;
        this.notifications = notifications;
    }

    @GetMapping("/slots")
    @PreAuthorize("hasRole('ADMISSIONS')")
    public List<SlotDto> findFreeSlots(@RequestParam String testTypeCode,
                                      @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                      @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return scheduling.findFreeSlots(testTypeCode, from, to);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMISSIONS')")
    public AppointmentDto book(@RequestBody BookingInput input) {
        if (notifications.getIfAvailable() == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Booking notifications are unavailable");
        }
        return scheduling.book(input.requestId(), input.roomCode(), input.startsAt());
    }

    @ExceptionHandler(BookingRejectedException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> rejected(BookingRejectedException failure) {
        return Map.of("error", "bad_request", "reason", failure.reason().name(), "message", failure.getMessage());
    }

    public record BookingInput(long requestId, String roomCode, LocalDateTime startsAt) {
    }
}
