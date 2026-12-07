package es.uclm.sescam.pacsadapter.web;

import es.uclm.sescam.pacsadapter.api.IPacsGateway;
import es.uclm.sescam.pacsadapter.api.PacsFailureDto;
import es.uclm.sescam.pacsadapter.api.PacsStatusDto;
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
import java.util.Optional;

import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Web slice test for the PACS integration status endpoint (CU-24-S).
 */
@WebMvcTest(PacsStatusController.class)
@AutoConfigureMockMvc(addFilters = true)
@Import(PacsStatusControllerTest.Security.class)
class PacsStatusControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private IPacsGateway gateway;

    @Test
    void administratorCanReadStatus() throws Exception {
        when(gateway.getStatus()).thenReturn(new PacsStatusDto(true,
                Optional.of(Instant.parse("2026-12-06T09:00:00Z")), List.of()));

        mockMvc.perform(get("/api/pacs/status").with(user("admin01").roles("ADMINISTRATOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(true))
                .andExpect(jsonPath("$.lastCheck").value("2026-12-06T09:00:00Z"))
                .andExpect(jsonPath("$.latestFailures").isArray());
    }

    @Test
    void statusIncludesLatestFailures() throws Exception {
        PacsFailureDto failure = new PacsFailureDto(Instant.parse("2026-12-06T09:00:00Z"),
                "findStudies", "The RIS/PACS cannot be reached (simulator in failure mode)");
        when(gateway.getStatus()).thenReturn(new PacsStatusDto(false, Optional.empty(), List.of(failure)));

        mockMvc.perform(get("/api/pacs/status").with(user("admin01").roles("ADMINISTRATOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false))
                .andExpect(jsonPath("$.latestFailures[0].operation").value("findStudies"));
    }

    @Test
    void nonAdministratorGetsForbidden() throws Exception {
        mockMvc.perform(get("/api/pacs/status").with(user("physician01").roles("PHYSICIAN")))
                .andExpect(status().isForbidden());
    }

    @Test
    void unauthenticatedGetsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/pacs/status")).andExpect(status().isUnauthorized());
    }

    @Configuration
    @EnableMethodSecurity
    static class Security {
        @Bean
        PacsStatusController controller(IPacsGateway gateway) {
            return new PacsStatusController(gateway);
        }
    }
}
