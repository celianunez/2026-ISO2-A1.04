package es.uclm.sescam.patient.api;

import es.uclm.sescam.patient.PatientTestApplication;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;

import static es.uclm.sescam.patient.api.PatientServiceContractTest.ADMISSIONS;
import static es.uclm.sescam.patient.api.PatientServiceContractTest.DATA;
import static es.uclm.sescam.patient.api.PatientServiceContractTest.IN_HCE;
import static es.uclm.sescam.patient.api.PatientServiceContractTest.authenticate;
import static org.assertj.core.api.Assertions.assertThat;

/** Contract test of {@link IPatientService} with the HCE simulator down: the fourth outcome of {@code lookUp}. */
@SpringBootTest(classes = PatientTestApplication.class, properties = {"spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.open-in-view=false", "radio.hce.simulator.mode=unavailable"})
class PatientServiceHceDownContractTest {

    @Autowired
    IPatientService service;

    @Autowired
    JdbcTemplate database;

    @BeforeEach
    void cleanFixtures() {
        database.update("delete from audit_entry");
        database.update("delete from patients");
        authenticate(ADMISSIONS, "ADMISSIONS");
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("lookUp: HCE_UNAVAILABLE is an outcome, not an error, and registration still works")
    void lookUpAnswersHceUnavailable() {
        PatientLookupDto answer = service.lookUp(IN_HCE);

        assertThat(answer.outcome()).isEqualTo(LookupOutcome.HCE_UNAVAILABLE);
        assertThat(answer.patient()).isEmpty();
        assertThat(answer.prefill()).isEmpty();
        assertThat(service.register(IN_HCE, DATA).active()).isTrue();
    }
}
