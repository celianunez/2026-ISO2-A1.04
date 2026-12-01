package es.uclm.sescam.hceadapter.web;

import es.uclm.sescam.hceadapter.api.HceStatusDto;
import es.uclm.sescam.hceadapter.api.IHceGateway;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Integration status for the administrator (CU-21). The page only reads; it never exposes patient data.
 */
@RestController
@RequestMapping("/api/hce")
public class HceStatusController {

    private final IHceGateway gateway;

    public HceStatusController(IHceGateway gateway) {
        this.gateway = gateway;
    }

    /**
     * Returns the state of the HCE / admission integration and the latest failures.
     *
     * @return the integration status
     */
    @GetMapping("/status")
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public HceStatusDto status() {
        return gateway.getStatus();
    }
}
