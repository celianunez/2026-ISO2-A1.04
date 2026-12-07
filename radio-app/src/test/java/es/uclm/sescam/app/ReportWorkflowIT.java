package es.uclm.sescam.app;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import es.uclm.sescam.request.api.RequestStatus;
import es.uclm.sescam.request.domain.DiagnosticRequest;
import es.uclm.sescam.request.infrastructure.DiagnosticRequestRepository;
import es.uclm.sescam.scheduling.domain.Appointment;
import es.uclm.sescam.scheduling.domain.Slot;
import es.uclm.sescam.scheduling.infrastructure.AppointmentRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:cu09-report-workflow-it")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ReportWorkflowIT {

    private static final String PHYSICIAN = "cu09-test-physician";
    private static final String PATIENT = "cu09-test-patient";
    private static final String TEST_TYPE = "RX-THORAX";
    private static final Instant CREATED = Instant.parse("2020-01-01T08:00:00Z");
    private static final LocalDateTime SLOT_START = LocalDateTime.parse("2020-01-02T10:00:00");

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper mapper;
    @Autowired private DiagnosticRequestRepository requests;
    @Autowired private AppointmentRepository appointments;

    @Test
    @WithMockUser(username = PHYSICIAN, roles = "PHYSICIAN")
    void recordsExecutionAndSignsOnlyTheCurrentReportRevision() throws Exception {
        DiagnosticRequest request = new DiagnosticRequest(PATIENT, TEST_TYPE, "Fictitious indication",
                "Fictitious justification", "ROUTINE", PHYSICIAN, CREATED);
        request.schedule();
        long requestId = requests.saveAndFlush(request).getId();
        long appointmentId = appointments.saveAndFlush(Appointment.book(requestId, PATIENT, TEST_TYPE,
                new Slot("RX-1", SLOT_START, SLOT_START.plusMinutes(15)), CREATED)).getId();

        mvc.perform(post("/api/executions/appointments/{id}", appointmentId).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("actualStart", SLOT_START.toString(),
                        "actualEnd", SLOT_START.plusMinutes(10).toString(), "roomOrEquipment", "RX-1"))))
                .andExpect(status().isCreated());

        assertReportSummary(requestId, "NONE", null);
        String path = "/api/reports/by-request/" + requestId;
        mvc.perform(get(path)).andExpect(status().isOk())
                .andExpect(jsonPath("$.execution.roomOrEquipment").value("RX-1"));
        JsonNode draft = saveDraft(path, "Initial findings");
        JsonNode current = saveDraft(path, "Reviewed findings");
        assertReportSummary(requestId, "DRAFT", 1);
        String sign = "/api/reports/" + current.get("reportId").asLong() + "/sign";
        String otherPhysician = "cu09-other-physician";

        mvc.perform(put(path + "/draft").with(user(otherPhysician).roles("PHYSICIAN")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("findings", "Rejected change", "conclusion", ""))))
                .andExpect(status().isForbidden());
        mvc.perform(post(sign).with(user(otherPhysician).roles("PHYSICIAN")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(signature(current)))
                .andExpect(status().isForbidden());

        mvc.perform(post(sign).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(signature(draft))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.reason").value("DRAFT_REPLACED"));
        assertThat(requests.findById(requestId).orElseThrow().getStatus()).isEqualTo(RequestStatus.PERFORMED);

        mvc.perform(post(sign).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(signature(current))).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SIGNED"));
        assertThat(requests.findById(requestId).orElseThrow().getStatus()).isEqualTo(RequestStatus.REPORTED);
        assertReportSummary(requestId, "SIGNED", 1);
        mvc.perform(get(path)).andExpect(status().isOk())
                .andExpect(jsonPath("$.report.findings").value("Reviewed findings"))
                .andExpect(jsonPath("$.execution.roomOrEquipment").value("RX-1"));
        mvc.perform(get("/api/notifications").with(user(PATIENT).roles("PATIENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].type").value("REPORT_AVAILABLE"));
    }

    private void assertReportSummary(long requestId, String status, Integer version) throws Exception {
        var response = mvc.perform(get("/api/reports/requests"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].requestId").value(requestId))
                .andExpect(jsonPath("$[0].status").value(status));
        if (version == null) {
            response.andExpect(jsonPath("$[0].version").doesNotExist());
        } else {
            response.andExpect(jsonPath("$[0].version").value(version));
        }
    }

    private JsonNode saveDraft(String path, String findings) throws Exception {
        return mapper.readTree(mvc.perform(put(path + "/draft").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("findings", findings, "conclusion", ""))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private String signature(JsonNode draft) throws Exception {
        return mapper.writeValueAsString(Map.of("draftId", draft.get("draftId").asLong(),
                "expectedRevision", draft.get("revision").asLong()));
    }
}
