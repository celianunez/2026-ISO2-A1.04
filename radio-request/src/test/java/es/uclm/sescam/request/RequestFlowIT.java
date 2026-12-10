package es.uclm.sescam.request;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import es.uclm.sescam.patient.api.IPatientService;
import es.uclm.sescam.patient.api.LookupOutcome;
import es.uclm.sescam.patient.api.PatientLookupDto;
import es.uclm.sescam.request.application.FollowUpService;
import es.uclm.sescam.request.application.RequestService;
import es.uclm.sescam.request.web.FollowUpSeriesController;
import es.uclm.sescam.request.web.RequestController;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * CU-06-S test case 12, integration with the simulators: a patient of the HCE simulator is registered with CU-12, a
 * physician prescribes a test of the seed catalogue (CU-23) with a seed priority (CU-17), and the request appears in
 * the pending list of admissions. Real patient, HCE simulator, catalogue, configuration, audit and request modules.
 */
@SpringBootTest(classes = RequestFlowIT.FlowApplication.class,
        properties = {"spring.jpa.hibernate.ddl-auto=create-drop", "spring.jpa.open-in-view=false"})
@AutoConfigureMockMvc
@ActiveProfiles("dev")
class RequestFlowIT {

    private static final String HCE_PATIENT = "DEMO-PATIENT-001";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private IPatientService patients;

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("12 HCE patient registered with CU-12 → prescribed by a physician → in the pending list")
    void aPrescriptionForARegisteredHcePatientReachesAdmissions() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("admissions01",
                "", AuthorityUtils.createAuthorityList("ROLE_ADMISSIONS")));
        PatientLookupDto lookup = patients.lookUp(HCE_PATIENT);
        assertThat(lookup.outcome()).isEqualTo(LookupOutcome.HCE_MATCH);
        patients.register(HCE_PATIENT, lookup.prefill().orElseThrow());
        SecurityContextHolder.clearContext();

        Map<String, Object> body = Map.of("patientId", HCE_PATIENT, "testTypeCode", "RX-THORAX",
                "clinicalIndication", "Persistent cough", "justification", "Rule out pneumonia", "priority", "URGENT");
        JsonNode created = json.readTree(mvc.perform(post("/api/requests")
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body))
                        .with(user("physician01").roles("PHYSICIAN")).with(csrf()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsByteArray());

        JsonNode pending = json.readTree(mvc.perform(get("/api/requests/pending")
                        .with(user("admissions01").roles("ADMISSIONS")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray());
        assertThat(pending).anySatisfy(request -> {
            assertThat(request.get("id").asLong()).isEqualTo(created.get("id").asLong());
            assertThat(request.get("patientId").asText()).isEqualTo(HCE_PATIENT);
            assertThat(request.get("status").asText()).isEqualTo("PENDING_APPOINTMENT");
        });
    }

    /** Composition of the modules involved in CU-06, with their dev seeds. */
    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @EnableMethodSecurity
    @EntityScan(basePackages = "es.uclm.sescam")
    @EnableJpaRepositories(basePackages = "es.uclm.sescam")
    @ComponentScan(basePackages = {"es.uclm.sescam.audit", "es.uclm.sescam.hceadapter", "es.uclm.sescam.patient",
        "es.uclm.sescam.catalogue", "es.uclm.sescam.configuration"})
    @Import({RequestService.class, FollowUpService.class, RequestController.class, FollowUpSeriesController.class})
    static class FlowApplication {

        @Bean
        SecurityFilterChain testSecurity(HttpSecurity http) throws Exception {
            return http
                    .authorizeHttpRequests(requests -> requests.anyRequest().authenticated())
                    .exceptionHandling(errors -> errors.authenticationEntryPoint(new HttpStatusEntryPoint(
                            HttpStatus.UNAUTHORIZED)))
                    .build();
        }
    }
}
