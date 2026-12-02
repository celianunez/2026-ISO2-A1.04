package es.uclm.sescam.patient;

import com.fasterxml.jackson.databind.ObjectMapper;
import es.uclm.sescam.audit.api.AuditEntryDto;
import es.uclm.sescam.audit.api.AuditQuery;
import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.patient.api.IPatientService;
import es.uclm.sescam.patient.api.PatientDataDto;
import es.uclm.sescam.patient.api.Sex;
import es.uclm.sescam.patient.domain.Patient;
import es.uclm.sescam.patient.infrastructure.PatientRepository;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@SpringBootTest(classes = PatientTestApplication.class,
        properties = {"spring.jpa.hibernate.ddl-auto=create-drop", "spring.jpa.open-in-view=false"})
@AutoConfigureMockMvc
abstract class PatientTestSupport {

    static final String BASE = "/api/patients";
    static final String ID = "DEMO-PATIENT-010";
    static final String UNKNOWN = "DEMO-UNKNOWN-999";
    static final String ADMISSIONS = "admissions01";
    static final String PHYSICIAN = "physician01";
    static final String ADMIN = "admin01";
    static final String NAME = "Demo Patient Ten";
    static final LocalDate BIRTH_DATE = LocalDate.of(1990, 2, 1);

    @Autowired
    MockMvc mvc;

    @Autowired
    ObjectMapper json;

    @Autowired
    IPatientService service;

    @Autowired
    PatientRepository patients;

    @Autowired
    IAuditService audit;

    @Autowired
    JdbcTemplate database;

    @BeforeEach
    void cleanFixtures() {
        database.update("delete from audit_entry");
        database.update("delete from patients");
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    static RequestPostProcessor admissions() {
        return user(ADMISSIONS).roles("ADMISSIONS");
    }

    static void authenticate(String actor, String role) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(actor, "", AuthorityUtils.createAuthorityList("ROLE_" + role)));
    }

    static PatientDataDto data(String name) {
        return new PatientDataDto(name, BIRTH_DATE, Sex.UNKNOWN, "", "");
    }

    void storePatient(String id, boolean active) {
        Patient patient = new Patient(id, data(NAME));
        if (!active) {
            patient.deactivate();
        }
        patients.saveAndFlush(patient);
    }

    List<AuditEntryDto> entries(String id) {
        return audit.query(new AuditQuery(null, null, null, null, null, id));
    }

    static Map<String, Object> registrationBody(String id, String name) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("identifier", id);
        body.put("name", name);
        body.put("birthDate", BIRTH_DATE.toString());
        return body;
    }

    MockHttpServletRequestBuilder registration(Map<String, Object> body) throws Exception {
        return withJson(post(BASE), body).with(admissions()).with(csrf());
    }

    MockHttpServletRequestBuilder withJson(MockHttpServletRequestBuilder request, Object body) throws Exception {
        return request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body));
    }
}
