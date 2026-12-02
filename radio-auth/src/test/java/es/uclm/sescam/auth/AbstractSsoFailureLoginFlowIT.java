package es.uclm.sescam.auth;

import es.uclm.sescam.audit.api.AuditResult;
import es.uclm.sescam.audit.api.IAuditService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Shared acceptance flow for each configured SSO integration failure mode. */
abstract class AbstractSsoFailureLoginFlowIT {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private IAuditService audit;

    @Test
    void loginFailsClearlyWithoutCreatingAnAuthenticatedSessionAndAuditsTheFailure() throws Exception {
        MockHttpSession session = new MockHttpSession();

        mvc.perform(post("/api/auth/login").session(session).contentType(APPLICATION_JSON)
                        .content("{\"token\":\"token-DEMO-PATIENT-001\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error").value("sso_unavailable"));

        assertThat(session.getAttribute("SPRING_SECURITY_CONTEXT")).isNull();
        mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isUnauthorized());
        verify(audit).record(isNull(), eq("LOGIN"), eq("auth/sso"), eq(AuditResult.FAILURE));
    }
}
