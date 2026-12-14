package es.uclm.sescam.request;

import es.uclm.sescam.catalogue.api.Modality;
import es.uclm.sescam.catalogue.api.TestTypeDto;
import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.request.api.NewFollowUpSeriesDto;
import es.uclm.sescam.request.api.PlannedFollowUpDto;
import es.uclm.sescam.request.api.SeriesStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneId;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** {@code IRequestService.getFollowUpCalendar} for CU-05 (D-65). */
class FollowUpCalendarTest extends RequestTestSupport {

    /** The day the tests run on: the clock of {@link RequestTestApplication}. */
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);

    @BeforeEach
    void suitableTestType() {
        when(catalogue.findTestType(TEST_TYPE)).thenReturn(Optional.of(new TestTypeDto(TEST_TYPE, "Thorax",
                Modality.values()[0], "R1", 15, "", false, false, "", true, true)));
    }

    @Test
    @DisplayName("CU-05: the patient sees their own active series with the planned dates still to come")
    void returnsOnlyOwnActiveSeriesWithFutureDates() {
        authenticate(PHYSICIAN, "PHYSICIAN");
        service.createFollowUpSeries(new NewFollowUpSeriesDto(PATIENT, TEST_TYPE, "Indication", "Justification",
                "ROUTINE", Period.ofMonths(1), TODAY, 3, null));
        service.createFollowUpSeries(new NewFollowUpSeriesDto(OTHER_PATIENT, TEST_TYPE, "Indication", "Justification",
                "ROUTINE", Period.ofMonths(1), TODAY, 3, null));
        long suspended = service.createFollowUpSeries(new NewFollowUpSeriesDto(PATIENT, TEST_TYPE, "Indication",
                "Justification", "ROUTINE", Period.ofMonths(1), TODAY.plusDays(10), 2, null)).id();
        service.suspendSeries(suspended);

        SecurityContextHolder.clearContext();
        authenticate(PATIENT, "PATIENT");

        assertThat(service.getFollowUpCalendar())
                .singleElement()
                .satisfies(entry -> {
                    assertThat(entry.testTypeCode()).isEqualTo(TEST_TYPE);
                    assertThat(entry.status()).isEqualTo(SeriesStatus.ACTIVE);
                    assertThat(entry.plannedDates()).extracting(PlannedFollowUpDto::date)
                            .containsExactly(TODAY, LocalDate.of(2027, 1, 2), LocalDate.of(2027, 2, 2));
                });
        assertThat(entriesOf(PATIENT)).filteredOn(entry -> entry.action().equals("READ"))
                .filteredOn(entry -> entry.resource().contains("/follow-up/"))
                .hasSize(1)
                .allSatisfy(entry -> {
                    assertThat(entry.role()).contains(Role.PATIENT);
                    assertThat(entry.userId()).isEqualTo(PATIENT);
                });
    }

    @Test
    @DisplayName("CU-05: the planned date of today keeps the request already generated for it")
    void keepsTheRequestAlreadyGenerated() {
        authenticate(PHYSICIAN, "PHYSICIAN");
        // The first date is today: its request is created at once (D-51).
        service.createFollowUpSeries(new NewFollowUpSeriesDto(PATIENT, TEST_TYPE, "Indication", "Justification",
                "ROUTINE", Period.ofWeeks(1), TODAY, 2, null));
        SecurityContextHolder.clearContext();
        authenticate(PATIENT, "PATIENT");

        assertThat(service.getFollowUpCalendar()).singleElement()
                .satisfies(entry -> {
                    assertThat(entry.plannedDates()).hasSize(2);
                    assertThat(entry.plannedDates().get(0).date()).isEqualTo(TODAY);
                    assertThat(entry.plannedDates().get(0).requestId()).isPresent();
                    assertThat(entry.plannedDates().get(1).date()).isEqualTo(TODAY.plusWeeks(1));
                    assertThat(entry.plannedDates().get(1).requestId()).isEmpty();
                });
    }

    @Test
    @DisplayName("CU-05: the calendar leaves out the dates already gone")
    void excludesPastDates() {
        authenticate(PHYSICIAN, "PHYSICIAN");
        service.createFollowUpSeries(new NewFollowUpSeriesDto(PATIENT, TEST_TYPE, "Indication", "Justification",
                "ROUTINE", Period.ofWeeks(1), TODAY, 3, null));
        SecurityContextHolder.clearContext();

        // The timer creates the request of the first date, on its day.
        clock.set(TODAY.atTime(7, 0).atZone(ZoneId.of("Europe/Madrid")).toInstant());
        service.generateDueFollowUps();

        // Two days later the date of the first request is past: it is left out of the calendar.
        clock.set(TODAY.plusDays(2).atTime(9, 0).atZone(ZoneId.of("Europe/Madrid")).toInstant());
        authenticate(PATIENT, "PATIENT");

        assertThat(service.getFollowUpCalendar()).singleElement()
                .satisfies(entry -> assertThat(entry.plannedDates()).extracting(PlannedFollowUpDto::date)
                        .containsExactly(TODAY.plusWeeks(1), TODAY.plusWeeks(2)));
    }

    @Test
    @DisplayName("CU-05: the calendar is empty when the patient has no active series")
    void emptyWhenThereAreNoActiveSeries() {
        authenticate(PATIENT, "PATIENT");

        assertThat(service.getFollowUpCalendar()).isEmpty();
    }

    @ParameterizedTest(name = "CU-05: role {0} cannot read the follow-up calendar")
    @ValueSource(strings = {"PHYSICIAN", "ADMISSIONS", "ADMINISTRATOR"})
    void onlyPatientRole(String role) {
        authenticate("someone", role);

        assertThatThrownBy(() -> service.getFollowUpCalendar()).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("CU-05: REST endpoint returns the calendar of the patient and denies the other roles")
    void restEndpoint() throws Exception {
        authenticate(PHYSICIAN, "PHYSICIAN");
        service.createFollowUpSeries(new NewFollowUpSeriesDto(PATIENT, TEST_TYPE, "Indication", "Justification",
                "ROUTINE", Period.ofMonths(1), TODAY, 2, null));
        SecurityContextHolder.clearContext();

        mvc.perform(get("/api/requests/follow-up/calendar").with(user(PATIENT).roles("PATIENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].seriesId").isNumber())
                .andExpect(jsonPath("$[0].testTypeCode").value(TEST_TYPE))
                .andExpect(jsonPath("$[0].status").value("ACTIVE"))
                .andExpect(jsonPath("$[0].plannedDates[0].date").value("2026-12-02"))
                .andExpect(jsonPath("$[0].plannedDates[0].requestId").isNumber())
                .andExpect(jsonPath("$[0].plannedDates[1].date").value("2027-01-02"))
                .andExpect(jsonPath("$[0].plannedDates[1].requestId").value(nullValue()));

        mvc.perform(get("/api/requests/follow-up/calendar").with(user("adm").roles("ADMISSIONS")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/requests/follow-up/calendar"))
                .andExpect(status().isUnauthorized());
    }
}
