package es.uclm.sescam.app;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import es.uclm.sescam.audit.api.IAuditService;
import jakarta.servlet.http.Cookie;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:cu17-audit-limit-it")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(ConfigurationAuditIT.ClockConfiguration.class)
class ConfigurationAuditIT {

    private static final String ADMIN = "cu17-test-admin";
    private static final String PRIORITY_LEVELS = "/api/config/priority-levels";
    private static final String AUDIT_PREFIX = "config/priority-levels/";
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-28T12:00:00Z"), ZoneOffset.UTC);

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper mapper;

    @Test
    @WithMockUser(username = ADMIN, roles = "ADMINISTRATOR")
    void savesAndAuditsAtTheLimitAndRejectsOneMoreCharacter() throws Exception {
        LocalDate validFrom = LocalDate.now(CLOCK);
        int overhead = auditResource("", validFrom).length();
        String accepted = "x".repeat(IAuditService.MAX_RESOURCE_LENGTH - overhead);
        Cookie csrf = mvc.perform(get("/index.html"))
                .andExpect(status().isOk())
                .andExpect(cookie().exists("XSRF-TOKEN"))
                .andReturn().getResponse().getCookie("XSRF-TOKEN");

        updatePriority(accepted, validFrom, csrf).andExpect(status().isNoContent());

        updatePriority(accepted + "x", validFrom, csrf)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("bad_request"));

        mvc.perform(get(PRIORITY_LEVELS))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].name").value(accepted));
        mvc.perform(get("/api/audit").param("user", ADMIN).param("resource", AUDIT_PREFIX))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].userId").value(ADMIN))
                .andExpect(jsonPath("$[0].resource").value(auditResource(accepted, validFrom)));
    }

    private ResultActions updatePriority(String name, LocalDate validFrom, Cookie csrf) throws Exception {
        String body = mapper.writeValueAsString(Map.of(
                "value", List.of(Map.of("code", "URGENT", "name", name, "rank", 1)),
                "validFrom", validFrom.toString()));
        return mvc.perform(put(PRIORITY_LEVELS).cookie(csrf).header("X-XSRF-TOKEN", csrf.getValue())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private String auditResource(String name, LocalDate validFrom) throws Exception {
        return AUDIT_PREFIX + mapper.writeValueAsString(List.of(List.of("URGENT", name, 1))) + "@" + validFrom;
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class ClockConfiguration {

        @Bean
        Clock configurationClock() {
            return CLOCK;
        }
    }
}
