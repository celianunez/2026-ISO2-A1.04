package es.uclm.sescam.scheduling.web;

import es.uclm.sescam.request.api.RequestFilter;
import es.uclm.sescam.request.api.RequestStatus;
import es.uclm.sescam.scheduling.application.PhysicianRequestView;
import es.uclm.sescam.scheduling.application.PhysicianRequestsService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * REST access of the physician to their requests with the appointment of each one (CU-08). Only physicians reach it
 * ({@code @PreAuthorize}, E2, D-09); the service checks the role again. The read-only agenda of CU-08 is
 * {@code GET /api/appointments/slots}.
 */
@RestController
@RequestMapping("/api/appointments/physician")
@PreAuthorize("hasRole('PHYSICIAN')")
public class PhysicianRequestsController {

    private final PhysicianRequestsService physicianRequests;

    public PhysicianRequestsController(PhysicianRequestsService physicianRequests) {
        this.physicianRequests = physicianRequests;
    }

    /** The requests of the physician of the session, newest first, filtered by patient, status and priority. */
    @GetMapping("/requests")
    public List<PhysicianRequestView> requests(
            @RequestParam(value = "patientId", required = false) String patientId,
            @RequestParam(value = "status", required = false) RequestStatus status,
            @RequestParam(value = "priority", required = false) String priority) {
        return physicianRequests.findMyRequests(new RequestFilter(patientId, status, priority));
    }
}
