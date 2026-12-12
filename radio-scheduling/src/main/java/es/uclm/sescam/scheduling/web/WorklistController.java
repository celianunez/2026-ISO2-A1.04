package es.uclm.sescam.scheduling.web;

import es.uclm.sescam.scheduling.api.ReassignmentDto;
import es.uclm.sescam.scheduling.api.WorklistEntryDto;
import es.uclm.sescam.scheduling.api.WorklistFilter;
import es.uclm.sescam.scheduling.application.DailyWorklistService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/**
 * REST access of admissions to the daily worklist (CU-14). Only admissions reaches it ({@code @PreAuthorize}, E4,
 * D-09); the service checks the role again.
 */
@RestController
@RequestMapping("/api/worklists")
@PreAuthorize("hasRole('ADMISSIONS')")
public class WorklistController {

    private final DailyWorklistService worklist;

    public WorklistController(DailyWorklistService worklist) {
        this.worklist = worklist;
    }

    /**
     * The appointments of a day in time order, cancelled ones included, optionally filtered by room or professional.
     */
    @GetMapping("/daily")
    public List<WorklistEntryDto> daily(
            @RequestParam("date") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(value = "roomCode", required = false) String roomCode,
            @RequestParam(value = "professionalId", required = false) String professionalId) {
        return worklist.getDailyWorklist(date, new WorklistFilter(roomCode, professionalId));
    }

    /** Moves an appointment to another room or assigns it a professional, at the same time. */
    @PostMapping("/{id}/reassign")
    public WorklistEntryDto reassign(@PathVariable("id") long id,
            @RequestBody(required = false) ReassignmentDto target) {
        return worklist.reassign(id, target);
    }
}
