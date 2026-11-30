package es.uclm.sescam.configuration.web;

import es.uclm.sescam.audit.api.AuditEntryDto;
import es.uclm.sescam.audit.api.AuditQuery;
import es.uclm.sescam.audit.api.AuditResult;
import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.configuration.ConfigurationTestStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;

import static es.uclm.sescam.configuration.ConfigurationTestStore.CLOCK;
import static es.uclm.sescam.configuration.ConfigurationTestStore.TODAY;
import static es.uclm.sescam.configuration.ConfigurationTestStore.countVersions;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(classes = ConfigurationControllerTest.WebConfig.class)
@AutoConfigureMockMvc
class ConfigurationControllerTest {

    private static final String USER = "configuration-web-test";
    private static final String AUDITED_ADMIN = "configuration-web-admin";
    private static final HttpSessionCsrfTokenRepository CSRF = new HttpSessionCsrfTokenRepository();

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate database;

    @Autowired
    private IAuditService audit;

    @ParameterizedTest
    @ValueSource(strings = {"PATIENT", "PHYSICIAN", "ADMISSIONS"})
    void rejectsRoomScheduleUpdates(String role) throws Exception {
        assertForbidden(Update.ROOM_SCHEDULE, role);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PATIENT", "PHYSICIAN", "ADMISSIONS"})
    void rejectsAppointmentPolicyUpdates(String role) throws Exception {
        assertForbidden(Update.APPOINTMENT_POLICY, role);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PATIENT", "PHYSICIAN", "ADMISSIONS"})
    void rejectsPriorityLevelUpdates(String role) throws Exception {
        assertForbidden(Update.PRIORITY_LEVELS, role);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PATIENT", "PHYSICIAN", "ADMISSIONS"})
    void rejectsReminderUpdates(String role) throws Exception {
        assertForbidden(Update.REMINDER, role);
    }

    @ParameterizedTest
    @EnumSource(Update.class)
    void requiresAuthenticationForReadsAndWrites(Update update) throws Exception {
        mvc.perform(get(update.readUrl())).andExpect(status().isUnauthorized());
        write(update, new MockHttpSession()).andExpect(status().isUnauthorized());
    }

    @ParameterizedTest
    @ValueSource(strings = {"PATIENT", "PHYSICIAN", "ADMISSIONS", "ADMINISTRATOR"})
    void allAuthenticatedRolesCanReadParameters(String role) throws Exception {
        for (Update update : Update.values()) {
            write(update, sessionFor("ADMINISTRATOR")).andExpect(status().isNoContent());
            mvc.perform(get(update.readUrl()).session(sessionFor(role))).andExpect(status().isOk());
        }
    }

    @Test
    void storesAnAdministratorChangeAndItsAuditEntry() throws Exception {
        Update update = Update.ROOM_SCHEDULE;
        String resource = "config/room-schedule/TEST-WEB/MON 09:00-15:00@" + TODAY;
        long versions = countVersions(database);
        write(update, sessionFor(AUDITED_ADMIN, "ADMINISTRATOR")).andExpect(status().isNoContent());

        assertEquals(versions + 1, countVersions(database));
        mvc.perform(get(update.path).param("date", TODAY.minusDays(1).toString())
                        .session(sessionFor("ADMINISTRATOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
        mvc.perform(get(update.readUrl()).session(sessionFor("ADMINISTRATOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].weekday").value("MONDAY"));
        var entries = audit.query(new AuditQuery(AUDITED_ADMIN, null, null, "config/"));
        assertEquals(1, entries.size());
        var entry = entries.get(0);
        assertEquals(AUDITED_ADMIN, entry.userId());
        assertEquals(CLOCK.instant(), entry.timestamp());
        assertEquals("UPDATE", entry.action());
        assertEquals(resource, entry.resource());
        assertEquals(AuditResult.SUCCESS, entry.result());
    }

    private void assertForbidden(Update update, String role) throws Exception {
        long versions = countVersions(database);
        var entries = auditEntries();

        write(update, sessionFor(role)).andExpect(status().isForbidden());

        assertEquals(versions, countVersions(database));
        assertEquals(entries, auditEntries());
    }

    private List<AuditEntryDto> auditEntries() {
        return audit.query(new AuditQuery(USER, null, null, "config/"));
    }

    private ResultActions write(Update update, MockHttpSession session) throws Exception {
        var request = new MockHttpServletRequest();
        request.setSession(session);
        var token = CSRF.generateToken(request);
        CSRF.saveToken(token, request, new MockHttpServletResponse());
        String body = """
                {"value":%s,"validFrom":"%s"}
                """.formatted(update.value, TODAY);
        return mvc.perform(put(update.path).session(session).header(token.getHeaderName(), token.getToken())
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static MockHttpSession sessionFor(String role) {
        return sessionFor(USER, role);
    }

    private static MockHttpSession sessionFor(String username, String role) {
        var authentication = UsernamePasswordAuthenticationToken.authenticated(
                username, null, List.of(new SimpleGrantedAuthority("ROLE_" + role)));
        var session = new MockHttpSession();
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
                new SecurityContextImpl(authentication));
        return session;
    }

    private enum Update {
        ROOM_SCHEDULE("/room-schedules/TEST-WEB", """
                [{"weekday":"MONDAY","opening":"09:00","closing":"15:00"}]
                """),
        APPOINTMENT_POLICY("/appointment-policy", """
                {"minNoticeHours":24,"maxHorizonDays":60,"cancellationDeadlineHours":12}
                """),
        PRIORITY_LEVELS("/priority-levels", """
                [{"code":"URGENT","name":"Urgent","rank":1}]
                """),
        REMINDER("/reminder-lead-time", "\"PT2H\"");

        private final String path;
        private final String value;

        Update(String path, String value) {
            this.path = "/api/config" + path;
            this.value = value;
        }

        String readUrl() {
            return this == ROOM_SCHEDULE ? path + "?date=" + TODAY : path;
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @Import({ConfigurationTestStore.class, ConfigurationController.class})
    static class WebConfig {

        @Bean
        SecurityFilterChain configurationSecurity(HttpSecurity http) throws Exception {
            return http.authorizeHttpRequests(requests -> requests.anyRequest().authenticated())
                    .exceptionHandling(errors -> errors.authenticationEntryPoint(
                            new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                    .csrf(csrf -> csrf.csrfTokenRepository(CSRF)
                            .csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler()))
                    .build();
        }
    }
}
