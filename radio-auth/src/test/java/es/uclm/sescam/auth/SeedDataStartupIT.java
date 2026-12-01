package es.uclm.sescam.auth;

import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.ssoadapter.infrastructure.SimulatedSsoGateway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Regression for #97: seed data must be available before the application accepts requests, so a login right after
 * startup does not fail with {@code no_role}.
 */
@SpringBootTest(classes = AuthTestApplication.class)
@AutoConfigureMockMvc
@Import(SimulatedSsoGateway.class)
@ActiveProfiles("dev")
class SeedDataStartupIT {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private IAuditService audit;

    @Test
    void loginWorksRightAfterContextStarts() throws Exception {
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"token-patient01\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("patient01"))
                .andExpect(jsonPath("$.roles[0]").value("PATIENT"));
    }
}
