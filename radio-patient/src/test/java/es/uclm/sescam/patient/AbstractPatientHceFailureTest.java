package es.uclm.sescam.patient;

import es.uclm.sescam.audit.api.AuditResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

abstract class AbstractPatientHceFailureTest extends PatientTestSupport {

    private static final String PATIENT_IDENTIFIER = "DEMO-PATIENT-002";

    abstract String expectedFailureMessage();

    @Test
    @DisplayName("T-29 HCE lookup failure is audited and manual registration still succeeds")
    void stillRegistersManuallyWhenHceLookupFails() throws Exception {
        mvc.perform(get(BASE + "/lookup/" + PATIENT_IDENTIFIER).with(admissions()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("HCE_UNAVAILABLE"));

        assertThat(entries(PATIENT_IDENTIFIER)).singleElement().satisfies(entry -> {
            assertThat(entry.action()).isEqualTo("HCE_LOOKUP");
            assertThat(entry.resource()).isEqualTo("patient/" + PATIENT_IDENTIFIER);
            assertThat(entry.result()).isEqualTo(AuditResult.FAILURE);
            assertThat(entry.userId()).isEqualTo(ADMISSIONS);
        });
        mvc.perform(get("/api/hce/status").with(user(ADMIN).roles("ADMINISTRATOR")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.available").value(false))
                .andExpect(jsonPath("$.latestFailures[0].operation").value("findPatient"))
                .andExpect(jsonPath("$.latestFailures[0].message").value(expectedFailureMessage()));

        mvc.perform(registration(registrationBody(PATIENT_IDENTIFIER, NAME))).andExpect(status().isCreated());

        assertThat(patients.existsById(PATIENT_IDENTIFIER)).isTrue();
        assertThat(entries(PATIENT_IDENTIFIER)).extracting("action")
                .containsExactlyInAnyOrder("HCE_LOOKUP", "CREATE");
    }
}
