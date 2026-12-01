package es.uclm.sescam.patient;

import es.uclm.sescam.audit.api.AuditEntryDto;
import es.uclm.sescam.audit.api.AuditResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@TestPropertySource(properties = "radio.hce.simulator.down=true")
class PatientHceUnavailableTest extends PatientTestSupport {

    @Test
    @DisplayName("T-29 the real HCE simulator reports the outage and manual registration still succeeds")
    void stillRegistersManuallyWhenHceIsDown() throws Exception {
        String external = "DEMO-PATIENT-002";

        mvc.perform(get(BASE + "/lookup/" + external).with(admissions()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("HCE_UNAVAILABLE"));

        assertThat(entries(external)).singleElement().satisfies(entry -> {
            assertThat(entry.action()).isEqualTo("HCE_LOOKUP");
            assertThat(entry.result()).isEqualTo(AuditResult.FAILURE);
            assertThat(entry.userId()).isEqualTo(ADMISSIONS);
        });
        mvc.perform(get("/api/hce/status").with(user(ADMIN).roles("ADMINISTRATOR")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.available").value(false))
                .andExpect(jsonPath("$.latestFailures[0].operation").value("findPatient"));

        mvc.perform(registration(registrationBody(external, NAME))).andExpect(status().isCreated());

        assertThat(patients.existsById(external)).isTrue();
        assertThat(entries(external)).extracting(AuditEntryDto::action)
                .containsExactlyInAnyOrder("HCE_LOOKUP", "CREATE");
    }
}
