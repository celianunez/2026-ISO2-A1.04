package es.uclm.sescam.feedback;

import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.feedback.domain.FeedbackIncident;
import es.uclm.sescam.feedback.infrastructure.FeedbackIncidentRepository;
import es.uclm.sescam.feedback.infrastructure.SurveyRepository;
import es.uclm.sescam.request.api.IRequestService;
import es.uclm.sescam.request.api.RequestDto;
import es.uclm.sescam.request.api.RequestOwnershipDto;
import es.uclm.sescam.request.api.RequestStatus;
import es.uclm.sescam.scheduling.api.ISchedulingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Optional;

import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * CU-04-S (#252) through the REST endpoints: the four operations of the page of the patient, the answers of the
 * server to the invalid input (400 naming the field) and to the survey that is already answered (409), and the
 * permissions (401 without a session, 403 without the patient role).
 */
@SpringBootTest(classes = FeedbackTestApplication.class,
        properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@AutoConfigureMockMvc
class FeedbackWebTest {

    private static final String PATIENT = "DEMO-PATIENT-001";
    private static final long REQUEST = 7L;

    @Autowired
    private MockMvc mvc;
    @Autowired
    private FeedbackIncidentRepository incidents;
    @Autowired
    private SurveyRepository surveys;
    @MockitoBean
    private IRequestService requests;
    @MockitoBean
    private ISchedulingService scheduling;
    @MockitoBean
    private IAuditService audit;

    @BeforeEach
    void prepare() {
        incidents.deleteAll();
        surveys.deleteAll();
    }

    @Test
    @DisplayName("POST /api/feedback/incidents: the incident of the patient is stored open")
    void storesAnIncident() throws Exception {
        mvc.perform(post("/api/feedback/incidents").with(user(PATIENT).roles("PATIENT")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\": \"The room was dirty\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.patientId").value(PATIENT))
                .andExpect(jsonPath("$.description").value("The room was dirty"))
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.appointmentId").doesNotExist());
    }

    @Test
    @DisplayName("GET /api/feedback/incidents: the list of the patient, newest first")
    void listsTheIncidents() throws Exception {
        incidents.save(FeedbackIncident.create(PATIENT, "The room was dirty", null, FeedbackTestApplication.NOW));

        mvc.perform(get("/api/feedback/incidents").with(user(PATIENT).roles("PATIENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].description").value("The room was dirty"))
                .andExpect(jsonPath("$[0].status").value("OPEN"));
    }

    @Test
    @DisplayName("GET /api/feedback/tests-awaiting-survey: the completed tests without a survey")
    void offersTheTestsAwaitingSurvey() throws Exception {
        when(requests.findMyRequestsAsPatient()).thenReturn(List.of(new RequestDto(REQUEST, PATIENT, "RX",
                "Fictitious indication", "Fictitious justification", "ROUTINE", RequestStatus.PERFORMED,
                "DEMO-PHYSICIAN", FeedbackTestApplication.NOW)));

        mvc.perform(get("/api/feedback/tests-awaiting-survey").with(user(PATIENT).roles("PATIENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(REQUEST));
    }

    @Test
    @DisplayName("POST /api/feedback/surveys/{id}: the answers of the patient are stored")
    void storesASurvey() throws Exception {
        when(requests.findOwnership(REQUEST)).thenReturn(Optional.of(new RequestOwnershipDto(REQUEST, PATIENT,
                "DEMO-PHYSICIAN", RequestStatus.PERFORMED)));

        mvc.perform(post("/api/feedback/surveys/" + REQUEST).with(user(PATIENT).roles("PATIENT")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"punctuality\": 4, \"treatment\": 5, \"information\": 3, \"comment\": \"Kind staff\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.requestId").value(REQUEST))
                .andExpect(jsonPath("$.answers.punctuality").value(4))
                .andExpect(jsonPath("$.answers.treatment").value(5))
                .andExpect(jsonPath("$.answers.information").value(3))
                .andExpect(jsonPath("$.answers.comment").value("Kind staff"));
    }

    @Test
    @DisplayName("E1: an invalid input is a bad request that names the field")
    void namesTheFieldOfAnInvalidInput() throws Exception {
        mvc.perform(post("/api/feedback/incidents").with(user(PATIENT).roles("PATIENT")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\": \"  \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("bad_request"))
                .andExpect(jsonPath("$.field").value("description"));
    }

    @Test
    @DisplayName("E2: a second survey of the same test is a conflict")
    void answersAConflictWhenTheSurveyIsAlreadyAnswered() throws Exception {
        when(requests.findOwnership(REQUEST)).thenReturn(Optional.of(new RequestOwnershipDto(REQUEST, PATIENT,
                "DEMO-PHYSICIAN", RequestStatus.PERFORMED)));
        String answers = "{\"punctuality\": 4, \"treatment\": 5, \"information\": 3}";
        mvc.perform(post("/api/feedback/surveys/" + REQUEST).with(user(PATIENT).roles("PATIENT")).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(answers)).andExpect(status().isCreated());

        mvc.perform(post("/api/feedback/surveys/" + REQUEST).with(user(PATIENT).roles("PATIENT")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(answers))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("survey_already_answered"));
    }

    @Test
    @DisplayName("E3: a user without the patient role is denied")
    void deniesAUserWithoutThePatientRole() throws Exception {
        mvc.perform(get("/api/feedback/incidents").with(user("DEMO-PHYSICIAN").roles("PHYSICIAN")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("E3: without a session the server asks for one")
    void asksForASession() throws Exception {
        mvc.perform(get("/api/feedback/incidents"))
                .andExpect(status().isUnauthorized());
    }
}
