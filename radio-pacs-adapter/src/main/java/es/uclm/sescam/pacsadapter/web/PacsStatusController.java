package es.uclm.sescam.pacsadapter.web;

import es.uclm.sescam.pacsadapter.api.IPacsGateway;
import es.uclm.sescam.pacsadapter.api.PacsStatusDto;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Integration status for the administrator (CU-24). The page only reads; it never exposes patient data or images.
 */
@RestController
@RequestMapping("/api/pacs")
public class PacsStatusController {

    private final IPacsGateway gateway;

    public PacsStatusController(IPacsGateway gateway) {
        this.gateway = gateway;
    }

    /**
     * Returns the state of the RIS/PACS integration and the latest failures.
     *
     * @return the integration status
     */
    @GetMapping("/status")
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public PacsStatusDto status() {
        return gateway.getStatus();
    }
}
