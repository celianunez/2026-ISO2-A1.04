package es.uclm.sescam.app;

import es.uclm.sescam.scheduling.domain.Appointment;
import es.uclm.sescam.scheduling.domain.Slot;
import es.uclm.sescam.scheduling.infrastructure.AppointmentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * CU-04-S (#252) with the real lookup of {@code radio-scheduling} and the real audit of {@code radio-audit}: an
 * incident about an appointment of another patient is rejected and leaves no successful {@code READ} of that
 * appointment in the log (D-10, D-69). The unit tests of the module mock the lookup, so they cannot see the entry
 * that the lookup of the scheduling module would write; this test is the one that proves that the denied access
 * leaves no trace of a read.
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:cu04-feedback-ownership-it;DB_CLOSE_DELAY=-1;"
        + "DATABASE_TO_UPPER=FALSE")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class FeedbackOwnershipIT {

    private static final String PATIENT = "cu04-it-patient";
    private static final String OTHER = "cu04-it-other";
    private static final long REQUEST = 9401L;
    private static final Instant BOOKED = Instant.parse("2026-12-09T08:00:00Z");
    private static final LocalDateTime START = LocalDateTime.of(2026, 12, 10, 9, 0);

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private AppointmentRepository appointments;

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM audit_entry");
        jdbc.update("DELETE FROM feedback_incidents");
        appointments.deleteAll();
    }

    @Test
    @WithMockUser(username = PATIENT, roles = "PATIENT")
    void aDeniedAppointmentLeavesNoSuccessfulReadInTheAudit() throws Exception {
        long foreign = book(OTHER);
        long own = book(PATIENT);

        mvc.perform(post("/api/feedback/incidents").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\": \"The room was dirty\", \"appointmentId\": " + foreign + "}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("bad_request"))
                .andExpect(jsonPath("$.field").value("appointmentId"))
                .andExpect(jsonPath("$.message").value("The appointment does not belong to the patient"));

        // The denied access leaves no successful read of the appointment of the other patient (D-10, D-69).
        assertThat(entries("patient/" + OTHER + "/appointment/" + foreign, "SUCCESS")).isEmpty();
        assertThat(entries("patient/" + OTHER + "/appointment/" + foreign, "FAILURE")).hasSize(1);

        // An incident about an own appointment is stored, and the read of that appointment is audited as a success.
        mvc.perform(post("/api/feedback/incidents").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\": \"The room was dirty\", \"appointmentId\": " + own + "}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.appointmentId").value(own));

        assertThat(entries("patient/" + PATIENT + "/appointment/" + own, "SUCCESS")).hasSize(1);
        assertThat(entries("patient/" + PATIENT + "/appointment/" + own, "FAILURE")).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM feedback_incidents", Long.class)).isEqualTo(1L);
    }

    @Test
    @WithMockUser(username = PATIENT, roles = "PATIENT")
    void anUnknownAppointmentGetsTheSameAnswerAndIsAuditedAsAFailure() throws Exception {
        mvc.perform(post("/api/feedback/incidents").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\": \"The room was dirty\", \"appointmentId\": 999999}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.field").value("appointmentId"))
                .andExpect(jsonPath("$.message").value("The appointment does not belong to the patient"));

        assertThat(entries("patient/" + PATIENT + "/appointment/999999", "SUCCESS")).isEmpty();
        assertThat(entries("patient/" + PATIENT + "/appointment/999999", "FAILURE")).hasSize(1);
    }

    private long book(String patientId) {
        return appointments.saveAndFlush(Appointment.book(REQUEST, patientId, "RX-THORAX",
                new Slot("RX-1", START, START.plusMinutes(15)), BOOKED)).getId();
    }

    private List<String> entries(String resource, String result) {
        return jdbc.queryForList("SELECT action FROM audit_entry WHERE resource = ? AND result = ?",
                String.class, resource, result);
    }
}
