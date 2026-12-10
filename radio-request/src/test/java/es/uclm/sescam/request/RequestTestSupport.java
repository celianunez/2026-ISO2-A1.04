package es.uclm.sescam.request;

import com.fasterxml.jackson.databind.ObjectMapper;
import es.uclm.sescam.audit.api.AuditEntryDto;
import es.uclm.sescam.audit.api.AuditQuery;
import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.catalogue.api.ICatalogueService;
import es.uclm.sescam.configuration.api.IConfigurationService;
import es.uclm.sescam.configuration.api.PriorityLevelDto;
import es.uclm.sescam.patient.api.IPatientService;
import es.uclm.sescam.patient.api.PatientDto;
import es.uclm.sescam.patient.api.Sex;
import es.uclm.sescam.request.api.IRequestService;
import es.uclm.sescam.request.domain.DiagnosticRequest;
import es.uclm.sescam.request.infrastructure.DiagnosticRequestRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Common fixtures of the CU-06-S tests: real request and audit modules on H2; the patient (CU-12), catalogue (CU-23)
 * and configuration (CU-17) modules are mocks with fictitious data.
 */
@SpringBootTest(classes = RequestTestApplication.class,
        properties = {"spring.jpa.hibernate.ddl-auto=create-drop", "spring.jpa.open-in-view=false"})
@AutoConfigureMockMvc
public abstract class RequestTestSupport {

    protected static final String BASE = "/api/requests";
    protected static final String PATIENT = "DEMO-PATIENT-001";
    protected static final String INACTIVE_PATIENT = "DEMO-PATIENT-002";
    protected static final String OTHER_PATIENT = "DEMO-PATIENT-003";
    protected static final String UNKNOWN_PATIENT = "DEMO-UNKNOWN-999";
    protected static final String TEST_TYPE = "RX-THORAX";
    protected static final String PHYSICIAN = "physician01";
    protected static final String OTHER_PHYSICIAN = "physician02";
    protected static final String ADMISSIONS = "admissions01";
    protected static final Instant NOW = RequestTestApplication.NOW;

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected ObjectMapper json;

    @Autowired
    protected IRequestService service;

    @Autowired
    protected DiagnosticRequestRepository requests;

    @Autowired
    protected IAuditService audit;

    @Autowired
    protected JdbcTemplate database;

    @MockitoBean
    protected IPatientService patients;

    @MockitoBean
    protected ICatalogueService catalogue;

    @MockitoBean
    protected IConfigurationService configuration;

    @Autowired
    protected TestClock clock;

    @BeforeEach
    void cleanFixtures() {
        clock.set(NOW);
        database.update("delete from audit_entry");
        database.update("delete from request_priority_changes");
        database.update("delete from follow_up_occurrences");
        database.update("delete from follow_up_series");
        database.update("delete from diagnostic_requests");
        when(patients.findById(anyString())).thenReturn(Optional.empty());
        when(patients.findById(PATIENT)).thenReturn(Optional.of(patient(PATIENT, true)));
        when(patients.findById(OTHER_PATIENT)).thenReturn(Optional.of(patient(OTHER_PATIENT, true)));
        when(patients.findById(INACTIVE_PATIENT)).thenReturn(Optional.of(patient(INACTIVE_PATIENT, false)));
        when(catalogue.isRequestable(anyString())).thenReturn(false);
        when(catalogue.isRequestable(TEST_TYPE)).thenReturn(true);
        when(configuration.getPriorityLevels()).thenReturn(List.of(
                new PriorityLevelDto("URGENT", "Urgent", 1),
                new PriorityLevelDto("PREFERENTIAL", "Preferential", 2),
                new PriorityLevelDto("ROUTINE", "Routine", 3)));
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    protected static void authenticate(String actor, String role) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(actor, "", AuthorityUtils.createAuthorityList("ROLE_" + role)));
    }

    protected static RequestPostProcessor physician() {
        return user(PHYSICIAN).roles("PHYSICIAN");
    }

    protected static RequestPostProcessor admissions() {
        return user(ADMISSIONS).roles("ADMISSIONS");
    }

    protected static PatientDto patient(String id, boolean active) {
        return new PatientDto(id, "Demo Patient", LocalDate.of(1980, 1, 1), Sex.UNKNOWN, "", "", active);
    }

    /** A valid body for {@code POST /api/requests}. */
    protected static Map<String, Object> validBody() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("patientId", PATIENT);
        body.put("testTypeCode", TEST_TYPE);
        body.put("clinicalIndication", "Persistent cough for three weeks");
        body.put("justification", "Rule out pneumonia");
        body.put("priority", "URGENT");
        return body;
    }

    protected MockHttpServletRequestBuilder prescription(Map<String, Object> body) throws Exception {
        return post(BASE).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body)).with(csrf());
    }

    /** Stores a request directly, to control who prescribed it, when, and its status. */
    protected DiagnosticRequest store(String patientId, String priority, String physicianId, Instant createdAt,
            boolean scheduled) {
        DiagnosticRequest request = new DiagnosticRequest(patientId, TEST_TYPE, "Indication", "Justification",
                priority, physicianId, createdAt);
        if (scheduled) {
            request.schedule();
        }
        return requests.saveAndFlush(request);
    }

    protected List<AuditEntryDto> entriesOf(String patientId) {
        return audit.query(new AuditQuery(null, null, null, null, null, patientId));
    }
}
