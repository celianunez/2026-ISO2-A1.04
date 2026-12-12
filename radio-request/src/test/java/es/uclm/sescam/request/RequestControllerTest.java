package es.uclm.sescam.request;

import com.fasterxml.jackson.databind.JsonNode;
import es.uclm.sescam.audit.api.AuditEntryDto;
import es.uclm.sescam.audit.api.AuditResult;
import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.request.api.RequestStatus;
import es.uclm.sescam.request.domain.DiagnosticRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MvcResult;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** CU-06-S test cases 1 to 8 through {@code /api/requests} (#74, specification of #72). */
class RequestControllerTest extends RequestTestSupport {

    @Test
    @DisplayName("1 a physician prescribes a valid request: 201, pending, physician of the session, audited")
    void createsAValidRequest() throws Exception {
        MvcResult result = mvc.perform(prescription(validBody()).with(physician()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.patientId").value(PATIENT))
                .andExpect(jsonPath("$.testTypeCode").value(TEST_TYPE))
                .andExpect(jsonPath("$.priority").value("URGENT"))
                .andExpect(jsonPath("$.status").value("PENDING_APPOINTMENT"))
                .andExpect(jsonPath("$.physicianId").value(PHYSICIAN))
                .andExpect(jsonPath("$.createdAt").value(NOW.toString()))
                .andReturn();

        long id = json.readTree(result.getResponse().getContentAsByteArray()).get("id").asLong();
        assertThat(requests.findById(id)).map(DiagnosticRequest::getStatus).contains(RequestStatus.PENDING_APPOINTMENT);
        List<AuditEntryDto> creations = entriesOf(PATIENT).stream().filter(e -> e.action().equals("CREATE")).toList();
        assertThat(creations).singleElement().satisfies(entry -> {
            assertThat(entry.userId()).isEqualTo(PHYSICIAN);
            assertThat(entry.role()).contains(Role.PHYSICIAN);
            assertThat(entry.resource()).isEqualTo("patient/" + PATIENT + "/request/" + id);
            assertThat(entry.result()).isEqualTo(AuditResult.SUCCESS);
        });
    }

    @Test
    @DisplayName("1b the priority is matched ignoring case and stored with the configured code")
    void storesTheConfiguredPriorityCode() throws Exception {
        Map<String, Object> body = validBody();
        body.put("priority", "routine");
        body.put("testTypeCode", " rx-thorax ");

        mvc.perform(prescription(body).with(physician()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.priority").value("ROUTINE"))
                .andExpect(jsonPath("$.testTypeCode").value(TEST_TYPE));
    }

    @ParameterizedTest(name = "2 missing {0} is 400 with that field (E1)")
    @ValueSource(strings = {"patientId", "testTypeCode", "clinicalIndication", "justification", "priority"})
    void rejectsAMissingField(String field) throws Exception {
        Map<String, Object> missing = validBody();
        missing.remove(field);
        Map<String, Object> blank = validBody();
        blank.put(field, "   ");

        for (Map<String, Object> body : List.of(missing, blank)) {
            mvc.perform(prescription(body).with(physician()))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.field").value(field));
        }
        assertThat(requests.count()).isZero();
    }

    @ParameterizedTest(name = "3 patient {0} is 400 patientId (E2)")
    @ValueSource(strings = {UNKNOWN_PATIENT, INACTIVE_PATIENT})
    void rejectsAPatientThatIsMissingOrInactive(String patientId) throws Exception {
        Map<String, Object> body = validBody();
        body.put("patientId", patientId);

        mvc.perform(prescription(body).with(physician()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.field").value("patientId"));
        assertThat(requests.count()).isZero();
    }

    @ParameterizedTest(name = "4 test type {0} is 400 testTypeCode (E2)")
    @ValueSource(strings = {"US-DEACTIVATED", "XX-UNKNOWN"})
    void rejectsATestTypeThatCannotBeRequested(String testTypeCode) throws Exception {
        Map<String, Object> body = validBody();
        body.put("testTypeCode", testTypeCode);

        mvc.perform(prescription(body).with(physician()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.field").value("testTypeCode"));
        assertThat(requests.count()).isZero();
    }

    @Test
    @DisplayName("5 a priority that is not configured is 400 priority")
    void rejectsAPriorityThatIsNotConfigured() throws Exception {
        Map<String, Object> body = validBody();
        body.put("priority", "SOON");

        mvc.perform(prescription(body).with(physician()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.field").value("priority"));
        assertThat(requests.count()).isZero();
    }

    @ParameterizedTest(name = "6 {0} cannot prescribe: 403 (E3)")
    @ValueSource(strings = {"PATIENT", "ADMISSIONS", "ADMINISTRATOR"})
    void forbidsPrescribingToOtherRoles(String role) throws Exception {
        mvc.perform(prescription(validBody()).with(user("someone").roles(role)))
                .andExpect(status().isForbidden());
        assertThat(requests.count()).isZero();
    }

    @Test
    @DisplayName("6b without a session every endpoint is 401")
    void needsASession() throws Exception {
        mvc.perform(prescription(validBody())).andExpect(status().isUnauthorized());
        mvc.perform(get(BASE)).andExpect(status().isUnauthorized());
        mvc.perform(get(BASE + "/pending")).andExpect(status().isUnauthorized());
        assertThat(requests.count()).isZero();
    }

    @ParameterizedTest(name = "6c {0} cannot list the requests of a physician: 403")
    @ValueSource(strings = {"PATIENT", "ADMISSIONS", "ADMINISTRATOR"})
    void forbidsThePhysicianListToOtherRoles(String role) throws Exception {
        mvc.perform(get(BASE).with(user("someone").roles(role))).andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("7 a physician only sees their own requests, newest first, and the filters work")
    void listsOnlyTheRequestsOfThePhysician() throws Exception {
        DiagnosticRequest first = store(PATIENT, "URGENT", PHYSICIAN, NOW.minusSeconds(300), false);
        DiagnosticRequest scheduled = store(PATIENT, "ROUTINE", PHYSICIAN, NOW.minusSeconds(200), true);
        DiagnosticRequest otherPatient = store(OTHER_PATIENT, "ROUTINE", PHYSICIAN, NOW.minusSeconds(100), false);
        store(PATIENT, "URGENT", OTHER_PHYSICIAN, NOW, false);

        assertThat(ids(BASE)).containsExactly(otherPatient.getId(), scheduled.getId(), first.getId());
        assertThat(ids(BASE + "?patientId=" + PATIENT)).containsExactly(scheduled.getId(), first.getId());
        assertThat(ids(BASE + "?status=SCHEDULED")).containsExactly(scheduled.getId());
        assertThat(ids(BASE + "?priority=URGENT")).containsExactly(first.getId());
        assertThat(ids(BASE + "?patientId=" + PATIENT + "&status=PENDING_APPOINTMENT&priority=URGENT"))
                .containsExactly(first.getId());
    }

    @Test
    @DisplayName("7b CU-08: the priority filter ignores case, and no match is an empty list (A1)")
    void filtersThePriorityIgnoringCase() throws Exception {
        DiagnosticRequest urgent = store(PATIENT, "URGENT", PHYSICIAN, NOW.minusSeconds(100), false);

        assertThat(ids(BASE + "?priority=urgent")).containsExactly(urgent.getId());
        assertThat(ids(BASE + "?priority=ROUTINE")).isEmpty();
        mvc.perform(get(BASE).param("priority", "  ").with(physician()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(urgent.getId()));
    }

    @Test
    @DisplayName("7c CU-08 E1: an unknown priority or status is 400 and lists nothing")
    void rejectsAnUnknownPriorityOrStatus() throws Exception {
        store(PATIENT, "URGENT", PHYSICIAN, NOW.minusSeconds(100), false);

        mvc.perform(get(BASE + "?priority=SOON").with(physician()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.field").value("priority"));
        mvc.perform(get(BASE + "?status=LOST").with(physician()))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("8 the pending list: most urgent first, then the oldest; scheduled requests are not there")
    void ordersThePendingList() throws Exception {
        DiagnosticRequest routineOldest = store(PATIENT, "ROUTINE", PHYSICIAN, NOW.minusSeconds(400), false);
        DiagnosticRequest urgentOld = store(OTHER_PATIENT, "URGENT", OTHER_PHYSICIAN, NOW.minusSeconds(300), false);
        DiagnosticRequest preferential = store(PATIENT, "PREFERENTIAL", PHYSICIAN, NOW.minusSeconds(250), false);
        DiagnosticRequest urgentNew = store(PATIENT, "URGENT", PHYSICIAN, NOW.minusSeconds(200), false);
        store(PATIENT, "URGENT", PHYSICIAN, NOW.minusSeconds(500), true);

        List<Long> pending = new ArrayList<>();
        JsonNode list = json.readTree(mvc.perform(get(BASE + "/pending").with(admissions()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray());
        list.forEach(node -> {
            assertThat(node.get("status").asText()).isEqualTo("PENDING_APPOINTMENT");
            pending.add(node.get("id").asLong());
        });

        assertThat(pending).containsExactly(urgentOld.getId(), urgentNew.getId(), preferential.getId(),
                routineOldest.getId());
    }

    @ParameterizedTest(name = "8b {0} cannot read the pending list: 403")
    @ValueSource(strings = {"PHYSICIAN", "PATIENT", "ADMINISTRATOR"})
    void forbidsThePendingListToOtherRoles(String role) throws Exception {
        mvc.perform(get(BASE + "/pending").with(user("someone").roles(role))).andExpect(status().isForbidden());
    }

    private List<Long> ids(String url) throws Exception {
        JsonNode list = json.readTree(mvc.perform(get(url).with(physician()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray());
        List<Long> ids = new ArrayList<>();
        list.forEach(node -> ids.add(node.get("id").asLong()));
        return ids;
    }
}
