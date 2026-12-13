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
 * CU-11-S (#258) on the real schema: the read-only queries of {@code radio-metrics} (D-63) run on the tables that
 * Hibernate creates from the entities of the other modules. The module tests use a copy of those columns, so this
 * test is the one that fails if a column read by the engine is renamed.
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:cu11-metrics-it;DB_CLOSE_DELAY=-1;DATABASE_TO_UPPER=FALSE")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(MetricsIT.ClockConfiguration.class)
class MetricsIT {

    private static final String PHYSICIAN = "cu11-it-physician";
    private static final ZoneId HOSPITAL = ZoneId.of("Europe/Madrid");
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-12T11:00:00Z"), HOSPITAL);

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @WithMockUser(username = PHYSICIAN, roles = "PHYSICIAN")
    void computesThePhysicianMetricsOnTheRealTables() throws Exception {
        jdbc.update("INSERT INTO test_type (code, name, modality, room, duration_minutes, needs_contrast, needs_consent,"
                + " suitable_for_follow_up, active) VALUES ('CU11-RX', 'Thorax', 'XRAY', 'RX-1', 15, FALSE, FALSE,"
                + " TRUE, TRUE)");
        jdbc.update("INSERT INTO system_parameter (parameter_group, parameter_key, valid_from, parameter_value)"
                + " VALUES ('PRIORITY_LEVELS', 'global', ?, ?)", LocalDate.of(2026, 11, 1),
                "[{\"code\":\"URGENT\",\"name\":\"Urgent\",\"rank\":1},"
                        + "{\"code\":\"ROUTINE\",\"name\":\"Routine\",\"rank\":2}]");
        request(9001, "URGENT", LocalDateTime.of(2026, 12, 1, 9, 0));
        execution(9001, 9101, LocalDateTime.of(2026, 12, 3, 9, 0));
        request(9002, "ROUTINE", LocalDateTime.of(2026, 12, 2, 0, 0));
        execution(9002, 9102, LocalDateTime.of(2026, 12, 6, 12, 0));
        jdbc.update("INSERT INTO follow_up_series (id, version, patient_id, test_type_code, clinical_indication,"
                + " justification, priority, recurrence, first_date, repetitions, anchor_date, anchor_index,"
                + " generated_count, status, physician_id, created_at) VALUES (9201, 0, 'DEMO-PATIENT-001', 'CU11-RX',"
                + " 'Fictitious', 'Fictitious', 'ROUTINE', 'P1W', ?, 2, ?, 0, 1, 'ACTIVE', ?, ?)",
                LocalDate.of(2026, 12, 2), LocalDate.of(2026, 12, 2), PHYSICIAN,
                ZonedDateTime.of(2026, 12, 1, 9, 0, 0, 0, HOSPITAL).toOffsetDateTime());
        jdbc.update("INSERT INTO follow_up_occurrences (series_id, series_position, planned_date, request_id)"
                + " VALUES (9201, 0, ?, 9002)", LocalDate.of(2026, 12, 2));

        mvc.perform(get("/api/metrics/physician").param("from", "2026-12-01").param("to", "2026-12-10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.waitByPriority[0].priority").value("URGENT"))
                .andExpect(jsonPath("$.waitByPriority[0].averageWaitDays").value(2.0))
                .andExpect(jsonPath("$.waitByPriority[1].priority").value("ROUTINE"))
                .andExpect(jsonPath("$.waitByPriority[1].averageWaitDays").value(4.5))
                .andExpect(jsonPath("$.resourceUse[0].roomCode").value("RX-1"))
                .andExpect(jsonPath("$.resourceUse[0].modality").value("XRAY"))
                .andExpect(jsonPath("$.resourceUse[0].performedTests").value(2))
                .andExpect(jsonPath("$.followUps.dueDates").value(1))
                .andExpect(jsonPath("$.followUps.performedOnTime").value(1))
                .andExpect(jsonPath("$.followUps.onTimePercentage").value(100.0));
    }

    private void request(long id, String priority, LocalDateTime prescribedAt) {
        jdbc.update("INSERT INTO diagnostic_requests (id, version, patient_id, test_type_code, clinical_indication,"
                + " justification, priority, status, physician_id, created_at) VALUES (?, 0, 'DEMO-PATIENT-001',"
                + " 'CU11-RX', 'Fictitious', 'Fictitious', ?, 'PERFORMED', ?, ?)", id, priority, PHYSICIAN,
                prescribedAt.atZone(HOSPITAL).toOffsetDateTime());
    }

    private void execution(long requestId, long appointmentId, LocalDateTime actualStart) {
        jdbc.update("INSERT INTO executions (request_id, appointment_id, actual_start, actual_end, room_or_equipment,"
                + " observations, physician_id, recorded_at) VALUES (?, ?, ?, ?, 'RX-1', '', ?, ?)", requestId,
                appointmentId, actualStart, actualStart.plusMinutes(15), PHYSICIAN,
                actualStart.plusMinutes(20).atZone(HOSPITAL).toOffsetDateTime());
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class ClockConfiguration {

        @Bean
        Clock metricsClock() {
            return CLOCK;
        }
    }
}
