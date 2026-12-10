package es.uclm.sescam.request;

import es.uclm.sescam.catalogue.api.Modality;
import es.uclm.sescam.catalogue.api.TestTypeDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** CU-07-S (#197) through {@code /api/requests/series}: the JSON of the client and the HTTP codes. */
class FollowUpSeriesControllerTest extends RequestTestSupport {

    private static final String SERIES = BASE + "/series";

    @BeforeEach
    void suitableTestType() {
        when(catalogue.findTestType(TEST_TYPE)).thenReturn(Optional.of(new TestTypeDto(TEST_TYPE, "Thorax",
                Modality.values()[0], "R1", 15, "", false, false, "", true, true)));
    }

    @Test
    @DisplayName("the physician orders, lists, modifies and suspends a series with ISO periods and dates")
    void managesASeriesOverRest() throws Exception {
        MvcResult created = mvc.perform(send(post(SERIES), validOrder()).with(physician()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.interval").value("P3M"))
                .andExpect(jsonPath("$.firstDate").value("2026-12-02"))
                .andExpect(jsonPath("$.repetitions").value(4))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.physicianId").value(PHYSICIAN))
                .andExpect(jsonPath("$.plannedDates.length()").value(4))
                .andExpect(jsonPath("$.plannedDates[0].date").value("2026-12-02"))
                .andExpect(jsonPath("$.plannedDates[0].requestId").isNumber())
                .andExpect(jsonPath("$.plannedDates[1].date").value("2027-03-02"))
                .andReturn();
        long id = json.readTree(created.getResponse().getContentAsByteArray()).get("id").asLong();

        mvc.perform(get(SERIES).with(physician()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(id));
        mvc.perform(send(put(SERIES + "/" + id), Map.of("interval", "P1M", "repetitions", 3)).with(physician()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.interval").value("P1M"))
                .andExpect(jsonPath("$.plannedDates[2].date").value("2027-02-02"));
        mvc.perform(post(SERIES + "/" + id + "/suspend").with(csrf()).with(physician()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUSPENDED"));
        assertThat(requests.findAll()).hasSize(1);
    }

    @Test
    @DisplayName("an invalid recurrence is 400 with the field")
    void anInvalidOrderIs400WithTheField() throws Exception {
        Map<String, Object> body = validOrder();
        body.put("endDate", "2027-06-01");

        mvc.perform(send(post(SERIES), body).with(physician()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.field").value("repetitions"));
    }

    @Test
    @DisplayName("an unknown series is 404 and a series of another physician is 403")
    void unknownAndForeignSeries() throws Exception {
        MvcResult created = mvc.perform(send(post(SERIES), validOrder()).with(physician()))
                .andExpect(status().isCreated()).andReturn();
        long id = json.readTree(created.getResponse().getContentAsByteArray()).get("id").asLong();

        mvc.perform(post(SERIES + "/9999/suspend").with(csrf()).with(physician()))
                .andExpect(status().isNotFound());
        mvc.perform(post(SERIES + "/" + id + "/suspend").with(csrf())
                        .with(user(OTHER_PHYSICIAN).roles("PHYSICIAN")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("forbidden"));
    }

    @Test
    @DisplayName("without a session the server returns 401")
    void withoutASessionIs401() throws Exception {
        mvc.perform(get(SERIES)).andExpect(status().isUnauthorized());
        mvc.perform(send(post(SERIES), validOrder())).andExpect(status().isUnauthorized());
    }

    @ParameterizedTest(name = "a user with role {0} receives 403")
    @ValueSource(strings = {"PATIENT", "ADMISSIONS", "ADMINISTRATOR"})
    void otherRolesAre403(String role) throws Exception {
        mvc.perform(get(SERIES).with(user("someone").roles(role))).andExpect(status().isForbidden());
        mvc.perform(send(post(SERIES), validOrder()).with(user("someone").roles(role)))
                .andExpect(status().isForbidden());
        assertThat(requests.findAll()).isEmpty();
    }

    private MockHttpServletRequestBuilder send(MockHttpServletRequestBuilder request, Map<String, Object> body)
            throws Exception {
        return request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body)).with(csrf());
    }

    private static Map<String, Object> validOrder() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("patientId", PATIENT);
        body.put("testTypeCode", TEST_TYPE);
        body.put("clinicalIndication", "Nodule follow-up");
        body.put("justification", "Check the size of the nodule");
        body.put("priority", "ROUTINE");
        body.put("interval", "P3M");
        body.put("firstDate", "2026-12-02");
        body.put("repetitions", 4);
        return body;
    }
}
