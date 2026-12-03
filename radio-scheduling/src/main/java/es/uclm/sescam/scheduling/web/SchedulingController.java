package es.uclm.sescam.scheduling.web;

import es.uclm.sescam.scheduling.api.SlotDto;
import es.uclm.sescam.scheduling.application.SchedulingService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/appointments")
public class SchedulingController {

    private final SchedulingService scheduling;

    public SchedulingController(SchedulingService scheduling) {
        this.scheduling = scheduling;
    }

    @GetMapping("/slots")
    @PreAuthorize("hasRole('ADMISSIONS')")
    public List<SlotDto> findFreeSlots(@RequestParam String testTypeCode,
                                      @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                      @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return scheduling.findFreeSlots(testTypeCode, from, to);
    }
}
