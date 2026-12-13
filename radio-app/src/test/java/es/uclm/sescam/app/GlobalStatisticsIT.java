package es.uclm.sescam.app;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/**
 * CU-22-S (#264) on the real schema: the read-only queries of {@code radio-metrics} (D-63) run on the tables that
 * Hibernate creates from the entities of the other modules, including the audit log of {@code radio-audit} (D-66).
 * The module test uses a copy of those columns, so this test is the one that fails if a column read by the global
 * statistics is renamed.
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:cu22-metrics-it;DB_CLOSE_DELAY=-1;DATABASE_TO_UPPER=FALSE")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(GlobalStatisticsIT.ClockConfiguration.class)
class GlobalStatisticsIT {

    private static final String ADMINISTRATOR = "cu22-it-admin";
    private static final ZoneId HOSPITAL = ZoneId.of("Europe/Madrid");
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-12T11:00:00Z"), HOSPITAL);

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @WithMockUser(username = ADMINISTRATOR, roles = "ADMINISTRATOR")
    void computesTheGlobalStatisticsOnTheRealTables() throws Exception {
        jdbc.update("INSERT INTO test_type (code, name, modality, room, duration_minutes, needs_contrast, needs_consent,"
                + " suitable_for_follow_up, active) VALUES ('CU22-RX', 'Thorax', 'XRAY', 'RX-1', 15, FALSE, FALSE,"
                + " TRUE, TRUE)");
        jdbc.update("INSERT INTO test_type (code, name, modality, room, duration_minutes, needs_contrast, needs_consent,"
                + " suitable_for_follow_up, active) VALUES ('CU22-CT', 'Head', 'CT', 'CT-1', 20, FALSE, FALSE,"
                + " TRUE, TRUE)");

        request(9201, "CU22-RX", LocalDateTime.of(2026, 12, 1, 9, 0));
        request(9202, "CU22-RX", LocalDateTime.of(2026, 12, 2, 9, 0));
        request(9203, "CU22-CT", LocalDateTime.of(2026, 12, 3, 9, 0));
        appointment(9201, "CU22-RX", LocalDateTime.of(2026, 12, 1, 10, 0));
        appointment(9202, "CU22-RX", LocalDateTime.of(2026, 12, 10, 23, 59));
        appointment(9203, "CU22-CT", LocalDateTime.of(2026, 12, 3, 10, 0));
        execution(9201, 9301, LocalDateTime.of(2026, 12, 1, 12, 0));
        execution(9201, 9302, LocalDateTime.of(2026, 12, 3, 12, 0));
        execution(9203, 9303, LocalDateTime.of(2026, 12, 5, 12, 0));

        auditEntry(LocalDateTime.of(2026, 12, 1, 9, 0), "cu22-it-physician", "PHYSICIAN");
        auditEntry(LocalDateTime.of(2026, 12, 2, 9, 0), "cu22-it-physician", "PHYSICIAN");
        auditEntry(LocalDateTime.of(2026, 12, 3, 9, 0), "cu22-it-admin", "ADMINISTRATOR");
        auditEntry(LocalDateTime.of(2026, 12, 4, 9, 0), "anonymous", null);
        auditEntry(LocalDateTime.of(2026, 12, 5, 9, 0), "system", null);

        mvc.perform(get("/api/metrics/global").param("from", "2026-12-01").param("to", "2026-12-10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activeUsers").value(2))
                .andExpect(jsonPath("$.requests").value(3))
                .andExpect(jsonPath("$.appointments").value(3))
                .andExpect(jsonPath("$.performedTests").value(2))
                .andExpect(jsonPath("$.byTestType.length()").value(2))
                .andExpect(jsonPath("$.byTestType[0].testTypeCode").value("CU22-CT"))
                .andExpect(jsonPath("$.byTestType[0].requests").value(1))
                .andExpect(jsonPath("$.byTestType[0].appointments").value(1))
                .andExpect(jsonPath("$.byTestType[0].performedTests").value(1))
                .andExpect(jsonPath("$.byTestType[1].testTypeCode").value("CU22-RX"))
                .andExpect(jsonPath("$.byTestType[1].requests").value(2))
                .andExpect(jsonPath("$.byTestType[1].appointments").value(2))
                .andExpect(jsonPath("$.byTestType[1].performedTests").value(1))
                .andExpect(jsonPath("$.byRole.length()").value(2))
                .andExpect(jsonPath("$.byRole[0].role").value("PHYSICIAN"))
                .andExpect(jsonPath("$.byRole[0].activeUsers").value(1))
                .andExpect(jsonPath("$.byRole[1].role").value("ADMINISTRATOR"))
                .andExpect(jsonPath("$.byRole[1].activeUsers").value(1));
    }

    private void request(long id, String testType, LocalDateTime prescribedAt) {
        jdbc.update("INSERT INTO diagnostic_requests (id, version, patient_id, test_type_code, clinical_indication,"
                + " justification, priority, status, physician_id, created_at) VALUES (?, 0, 'DEMO-PATIENT-001',"
                + " ?, 'Fictitious', 'Fictitious', 'ROUTINE', 'PERFORMED', 'cu22-it-physician', ?)", id, testType,
                prescribedAt.atZone(HOSPITAL).toOffsetDateTime());
    }

    private void appointment(long requestId, String testType, LocalDateTime bookedAt) {
        jdbc.update("INSERT INTO appointments (version, request_id, patient_id, test_type_code, room_code, starts_at,"
                + " ends_at, booked_at, status) VALUES (0, ?, 'DEMO-PATIENT-001', ?, 'RX-1', ?, ?, ?, 'BOOKED')",
                requestId, testType, bookedAt.plusDays(1), bookedAt.plusDays(1).plusMinutes(15),
                bookedAt.atZone(HOSPITAL).toOffsetDateTime());
    }

    private void execution(long requestId, long appointmentId, LocalDateTime actualStart) {
        jdbc.update("INSERT INTO executions (request_id, appointment_id, actual_start, actual_end, room_or_equipment,"
                + " observations, physician_id, recorded_at) VALUES (?, ?, ?, ?, 'RX-1', '', 'cu22-it-physician', ?)",
                requestId, appointmentId, actualStart, actualStart.plusMinutes(15),
                actualStart.plusMinutes(20).atZone(HOSPITAL).toOffsetDateTime());
    }

    private void auditEntry(LocalDateTime occurredAt, String userId, String role) {
        jdbc.update("INSERT INTO audit_entry (occurred_at, user_id, user_role, action, resource, result)"
                        + " VALUES (?, ?, ?, 'READ', 'test/resource', 'SUCCESS')",
                occurredAt.atZone(HOSPITAL).toOffsetDateTime(), userId, role);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class ClockConfiguration {

        @Bean
        Clock metricsClock() {
            return CLOCK;
        }
    }
}
