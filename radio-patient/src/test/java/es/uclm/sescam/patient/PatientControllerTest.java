package es.uclm.sescam.patient;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PatientControllerTest extends PatientTestSupport {

    private static final String NEW_ID = "DEMO-PATIENT-020";

    @ParameterizedTest(name = "T-01 rejects name with whitespace only={0}")
    @ValueSource(booleans = {false, true})
    void rejectsMissingOrBlankName(boolean blank) throws Exception {
        Map<String, Object> input = registrationBody(ID, "   ");
        if (!blank) {
            input.remove("name");
        }
        rejectRegistration(input, "name");
    }

    @Test
    @DisplayName("T-02 rejects a missing birth date")
    void rejectsMissingBirthDate() throws Exception {
        Map<String, Object> input = registrationBody(ID, NAME);
        input.remove("birthDate");
        rejectRegistration(input, "birthDate");
    }

    @Test
    @DisplayName("T-05 rejects a blank identifier")
    void rejectsBlankIdentifier() throws Exception {
        rejectRegistration(registrationBody("  ", NAME), "identifier");
    }

    @ParameterizedTest(name = "Registration rejects identifier {0} outside one URL segment")
    @ValueSource(strings = {"DEMO/PATIENT-010", "DEMO%2FPATIENT-010", ".", ".."})
    void rejectsIdentifiersThatCannotBeAddressedAsOneSegment(String identifier) throws Exception {
        rejectRegistration(registrationBody(identifier, NAME), "identifier");
    }

    @ParameterizedTest(name = "T-14 {0} receives 403 on {2}")
    @MethodSource("forbiddenRequests")
    void forbidsNonAdmissions(String actor, String role, Endpoint endpoint) throws Exception {
        storePatient(ID, true);
        var original = patients.findById(ID).orElseThrow().toDto();

        mvc.perform(endpointRequest(endpoint).with(user(actor).roles(role))).andExpect(status().isForbidden());

        assertThat(patients.findById(ID).orElseThrow().toDto()).isEqualTo(original);
        assertThat(patients.existsById(NEW_ID)).isFalse();
        assertThat(database.queryForObject("select count(*) from audit_entry", Integer.class)).isZero();
    }

    @ParameterizedTest(name = "T-15 anonymous caller receives 401 on {0}")
    @EnumSource(Endpoint.class)
    void requiresSession(Endpoint endpoint) throws Exception {
        mvc.perform(endpointRequest(endpoint)).andExpect(status().isUnauthorized());
    }

    @ParameterizedTest(name = "T-16 admissions succeeds on {0}")
    @EnumSource(Endpoint.class)
    void permitsAdmissions(Endpoint endpoint) throws Exception {
        storePatient(ID, true);

        mvc.perform(endpointRequest(endpoint).with(admissions())).andExpect(status().is(endpoint.success));
    }

    @Test
    @DisplayName("T-20 deactivating an unknown patient returns 404")
    void deactivatingMissingPatientReturnsNotFound() throws Exception {
        mvc.perform(post(BASE + "/" + UNKNOWN + "/deactivate").with(admissions()).with(csrf()))
                .andExpect(status().isNotFound());
        assertThat(entries(UNKNOWN)).isEmpty();
    }

    private void rejectRegistration(Map<String, Object> input, String field) throws Exception {
        mvc.perform(registration(input)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.field").value(field));
        assertThat(patients.count()).isZero();
        assertThat(database.queryForObject("select count(*) from audit_entry", Integer.class)).isZero();
    }

    private MockHttpServletRequestBuilder endpointRequest(Endpoint endpoint) throws Exception {
        MockHttpServletRequestBuilder request = request(endpoint.method, endpoint.path).with(csrf());
        return switch (endpoint) {
            case REGISTER -> withJson(request, registrationBody(NEW_ID, NAME));
            case UPDATE -> withJson(request, data("Demo Corrected Name"));
            default -> request;
        };
    }

    private static Stream<Arguments> forbiddenRequests() {
        return Stream.of(List.of(PHYSICIAN, "PHYSICIAN"), List.of("patient01", "PATIENT"),
                        List.of(ADMIN, "ADMINISTRATOR"))
                .flatMap(role -> Arrays.stream(Endpoint.values())
                        .map(endpoint -> Arguments.of(role.get(0), role.get(1), endpoint)));
    }

    enum Endpoint {
        LOOKUP(HttpMethod.GET, BASE + "/lookup/" + ID, 200),
        GET(HttpMethod.GET, BASE + "/" + ID, 200),
        SEARCH(HttpMethod.GET, BASE, 200),
        REGISTER(HttpMethod.POST, BASE, 201),
        UPDATE(HttpMethod.PUT, BASE + "/" + ID, 200),
        DEACTIVATE(HttpMethod.POST, BASE + "/" + ID + "/deactivate", 204);

        private final HttpMethod method;
        private final String path;
        private final int success;

        Endpoint(HttpMethod method, String path, int success) {
            this.method = method;
            this.path = path;
            this.success = success;
        }
    }
}
