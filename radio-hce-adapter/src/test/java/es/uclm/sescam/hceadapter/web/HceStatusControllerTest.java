package es.uclm.sescam.hceadapter.web;

import es.uclm.sescam.hceadapter.api.HceStatusDto;
import es.uclm.sescam.hceadapter.api.IHceGateway;
import es.uclm.sescam.hceadapter.api.IntegrationFailureDto;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Web slice test for the HCE integration status endpoint (CU-21-S).
 */
@WebMvcTest(HceStatusController.class)
@AutoConfigureMockMvc(addFilters = true)
@Import(HceStatusControllerTest.Security.class)
class HceStatusControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private IHceGateway gateway;

    @Test
    void administratorCanReadStatus() throws Exception {
        when(gateway.getStatus()).thenReturn(new HceStatusDto(true, List.of()));

        mockMvc.perform(get("/api/hce/status").with(user("admin01").roles("ADMINISTRATOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(true))
                .andExpect(jsonPath("$.latestFailures").isArray());
    }

    @Test
    void statusIncludesLatestFailures() throws Exception {
        IntegrationFailureDto failure = new IntegrationFailureDto(Instant.parse("2026-12-01T09:00:00Z"),
                "findPatient", "The HCE / admission system cannot be reached (simulator in failure mode)");
        when(gateway.getStatus()).thenReturn(new HceStatusDto(false, List.of(failure)));

        mockMvc.perform(get("/api/hce/status").with(user("admin01").roles("ADMINISTRATOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false))
                .andExpect(jsonPath("$.latestFailures[0].operation").value("findPatient"));
    }

    @Test
    void nonAdministratorGetsForbidden() throws Exception {
        mockMvc.perform(get("/api/hce/status").with(user("physician01").roles("PHYSICIAN")))
                .andExpect(status().isForbidden());
    }

    @Test
    void unauthenticatedGetsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/hce/status")).andExpect(status().isUnauthorized());
    }

    @Configuration
    @EnableMethodSecurity
    static class Security {
        @Bean
        HceStatusController controller(IHceGateway gateway) {
            return new HceStatusController(gateway);
        }
    }
}
