package es.uclm.sescam.metrics;

import es.uclm.sescam.audit.api.AuditEntryDto;
import es.uclm.sescam.audit.api.AuditQuery;
import es.uclm.sescam.audit.api.IAuditService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * CU-11-S (#258) through {@code GET /api/metrics/physician}: the test cases approved by David on 12/12 (1 to 8; the
 * tolerance edge of case 8 is also in {@code PhysicianMetricsCalculatorTest}).
 */
class PhysicianMetricsControllerTest extends MetricsTestSupport {

    private static final String URL = "/api/metrics/physician";

    @Autowired
    private IAuditService audit;

    @BeforeEach
    void catalogue() {
        catalogueAndLevels();
    }

    /**
     * The data of the hand calculation, 01/12 to 10/12: URGENT waits 1 and 2 days, ROUTINE waits 10 days, nothing
     * PREFERENTIAL; two tests in RX-1 (XRAY) and one in CT-1 (CT). Request 4 is of another physician.
     */
    private void handCalculationData() {
        request(1, PHYSICIAN, "URGENT", RX, at(12, 1, 9));
        execution(1, at(12, 2, 9), "RX-1");
        request(2, PHYSICIAN, "URGENT", RX, at(12, 2, 9));
        execution(2, at(12, 4, 9), "RX-1");
        request(3, PHYSICIAN, "ROUTINE", CT, at(11, 25, 9));
        execution(3, at(12, 5, 9), "CT-1");
        request(4, OTHER_PHYSICIAN, "URGENT", CT, at(12, 1, 9));
        execution(4, at(12, 6, 9), "CT-2");
    }

    private ResultActions metrics(String from, String to) throws Exception {
        return mvc.perform(get(URL).param("from", from).param("to", to));
    }

    @Test
    @WithMockUser(username = PHYSICIAN, roles = "PHYSICIAN")
    @DisplayName("2: each indicator matches the hand calculation")
    void matchesTheHandCalculation() throws Exception {
        handCalculationData();
        series(1, PHYSICIAN);
        for (int day : new int[] {1, 2, 3, 4, 8}) {
            request(100 + day, PHYSICIAN, "ROUTINE", RX, at(12, day, 0));
            plannedDate(1, LocalDate.of(2026, 12, day), 100 + day);
        }
        execution(101, at(12, 3, 9), "RX-2");   // +2 days: on time
        execution(102, at(12, 9, 9), "RX-2");   // +7 days: on time
        execution(103, at(12, 11, 9), "RX-2");  // +8 days: late
        execution(104, at(12, 4, 9), "RX-2");   // same day: on time
        // 08/12 not performed and its tolerance ends on 15/12 (today is 12/12): not counted yet.

        metrics("2026-12-01", "2026-12-10")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.period.from").value("2026-12-01"))
                .andExpect(jsonPath("$.period.to").value("2026-12-10"))
                .andExpect(jsonPath("$.waitByPriority.length()").value(3))
                .andExpect(jsonPath("$.waitByPriority[0].priority").value("URGENT"))
                .andExpect(jsonPath("$.waitByPriority[0].performedTests").value(2))
                .andExpect(jsonPath("$.waitByPriority[0].averageWaitDays").value(1.5))
                .andExpect(jsonPath("$.waitByPriority[1].priority").value("PREFERENTIAL"))
                .andExpect(jsonPath("$.waitByPriority[1].performedTests").value(0))
                .andExpect(jsonPath("$.waitByPriority[1].averageWaitDays").value(nullValue()))
                .andExpect(jsonPath("$.waitByPriority[2].priority").value("ROUTINE"))
                // (10 + 2.375 + 7.375 + 0.375) / 4: request 3 and the follow-ups 101, 102 and 104 (103 is after the period).
                .andExpect(jsonPath("$.waitByPriority[2].performedTests").value(4))
                .andExpect(jsonPath("$.waitByPriority[2].averageWaitDays").value(5.03))
                .andExpect(jsonPath("$.resourceUse.length()").value(3))
                .andExpect(jsonPath("$.resourceUse[0].roomCode").value("RX-2"))
                .andExpect(jsonPath("$.resourceUse[0].modality").value("XRAY"))
                .andExpect(jsonPath("$.resourceUse[0].performedTests").value(3))
                .andExpect(jsonPath("$.resourceUse[1].roomCode").value("RX-1"))
                .andExpect(jsonPath("$.resourceUse[1].performedTests").value(2))
                .andExpect(jsonPath("$.resourceUse[2].roomCode").value("CT-1"))
                .andExpect(jsonPath("$.resourceUse[2].modality").value("CT"))
                .andExpect(jsonPath("$.resourceUse[2].performedTests").value(1))
                .andExpect(jsonPath("$.followUps.dueDates").value(4))
                .andExpect(jsonPath("$.followUps.performedOnTime").value(3))
                .andExpect(jsonPath("$.followUps.onTimePercentage").value(75.0));
    }

    @Test
    @WithMockUser(username = OTHER_PHYSICIAN, roles = "PHYSICIAN")
    @DisplayName("1: with requests of two physicians, each one sees only their own")
    void countsOnlyTheOwnRequests() throws Exception {
        handCalculationData();
        series(2, PHYSICIAN);
        plannedDate(2, LocalDate.of(2026, 12, 1), 1);

        metrics("2026-12-01", "2026-12-10")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.waitByPriority[0].priority").value("URGENT"))
                .andExpect(jsonPath("$.waitByPriority[0].performedTests").value(1))
                .andExpect(jsonPath("$.waitByPriority[0].averageWaitDays").value(5.0))
                .andExpect(jsonPath("$.waitByPriority[2].performedTests").value(0))
                .andExpect(jsonPath("$.resourceUse.length()").value(1))
                .andExpect(jsonPath("$.resourceUse[0].roomCode").value("CT-2"))
                .andExpect(jsonPath("$.followUps.dueDates").value(0));
    }

    @Test
    @WithMockUser(username = PHYSICIAN, roles = "PHYSICIAN")
    @DisplayName("3: a period without requests gives empty indicators, not an error (A1)")
    void anEmptyPeriodGivesEmptyIndicators() throws Exception {
        handCalculationData();

        metrics("2026-10-01", "2026-10-31")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.waitByPriority.length()").value(3))
                .andExpect(jsonPath("$.waitByPriority[0].performedTests").value(0))
                .andExpect(jsonPath("$.waitByPriority[0].averageWaitDays").value(nullValue()))
                .andExpect(jsonPath("$.resourceUse.length()").value(0))
                .andExpect(jsonPath("$.followUps.dueDates").value(0))
                .andExpect(jsonPath("$.followUps.performedOnTime").value(0))
                .andExpect(jsonPath("$.followUps.onTimePercentage").value(nullValue()));
    }

    @Test
    @WithMockUser(username = PHYSICIAN, roles = "PHYSICIAN")
    @DisplayName("4: tests at 00:00 of the first day and 23:59 of the last count; the next day does not")
    void theDaysOfThePeriodAreIncluded() throws Exception {
        request(1, PHYSICIAN, "URGENT", RX, at(11, 30, 0));
        execution(1, at(12, 1, 0), "RX-1");
        request(2, PHYSICIAN, "URGENT", RX, at(11, 30, 0));
        execution(2, at(12, 10, 23).plusMinutes(59), "RX-1");
        request(3, PHYSICIAN, "URGENT", RX, at(11, 30, 0));
        execution(3, at(12, 11, 0), "RX-1");
        request(4, PHYSICIAN, "URGENT", RX, at(11, 29, 0));
        execution(4, at(11, 30, 23).plusMinutes(59), "RX-1");

        metrics("2026-12-01", "2026-12-10")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.waitByPriority[0].performedTests").value(2))
                .andExpect(jsonPath("$.resourceUse[0].performedTests").value(2));
    }

    @Test
    @WithMockUser(username = PHYSICIAN, roles = "PHYSICIAN")
    @DisplayName("5: an end before the start or 367 days is 400 on the field to; 366 days are accepted (E1)")
    void rejectsAnInvalidPeriod() throws Exception {
        metrics("2026-12-10", "2026-12-09")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("bad_request"))
                .andExpect(jsonPath("$.field").value("to"));
        metrics("2025-12-11", "2026-12-12")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.field").value("to"));
        metrics("2025-12-12", "2026-12-12")
                .andExpect(status().isOk());
        metrics("not-a-date", "2026-12-12")
                .andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(username = PHYSICIAN, roles = "PHYSICIAN")
    @DisplayName("without dates, the period is the last 30 days up to today")
    void theDefaultPeriodIsTheLast30Days() throws Exception {
        mvc.perform(get(URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.period.from").value("2026-11-13"))
                .andExpect(jsonPath("$.period.to").value("2026-12-12"));
    }

    @Test
    @DisplayName("6: without a session the answer is 401 (E2)")
    void withoutASessionIs401() throws Exception {
        metrics("2026-12-01", "2026-12-10").andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(username = "admissions01", roles = "ADMISSIONS")
    @DisplayName("6: a user without the physician role gets 403 (E2)")
    void anotherRoleIs403() throws Exception {
        metrics("2026-12-01", "2026-12-10").andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = PHYSICIAN, roles = "PHYSICIAN")
    @DisplayName("7: each consultation is audited with the physician and the period (D-10)")
    void theConsultationIsAudited() throws Exception {
        String resource = "metrics/physician/2026-09-01/2026-09-30";

        metrics("2026-09-01", "2026-09-30").andExpect(status().isOk());

        List<AuditEntryDto> entries = audit.query(new AuditQuery(PHYSICIAN, null, null, resource));
        assertThat(entries).hasSize(1);
        assertThat(entries.get(0).action()).isEqualTo("READ");
        assertThat(entries.get(0).resource()).isEqualTo(resource);
    }

    @Test
    @WithMockUser(username = PHYSICIAN, roles = "PHYSICIAN")
    @DisplayName("8: a planned date the timer has not generated counts as late once its 7 days are over (D-60)")
    void aDateWithoutItsRequestCountsAsLate() throws Exception {
        // 02/11 generated and performed on 04/11 (on time); 09/11 never generated (for example, the patient is
        // inactive) and its 7 days ended on 16/11: due and late. Today is 12/12.
        series(3, PHYSICIAN, "ACTIVE", "P1W", LocalDate.of(2026, 11, 2), 1, 2);
        request(301, PHYSICIAN, "ROUTINE", RX, at(11, 2, 0));
        plannedDate(3, LocalDate.of(2026, 11, 2), 301);
        execution(301, at(11, 4, 9), "RX-1");
        // 07/12 not generated yet, but its 7 days end on 14/12: not counted yet.
        series(4, PHYSICIAN, "ACTIVE", "P1W", LocalDate.of(2026, 12, 7), 0, 1);
        // An overdue date of another physician never counts (D-47).
        series(5, OTHER_PHYSICIAN, "ACTIVE", "P1W", LocalDate.of(2026, 11, 2), 0, 1);

        metrics("2026-11-01", "2026-12-10")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.followUps.dueDates").value(2))
                .andExpect(jsonPath("$.followUps.performedOnTime").value(1))
                .andExpect(jsonPath("$.followUps.onTimePercentage").value(50.0));
    }

    @Test
    @WithMockUser(username = PHYSICIAN, roles = "PHYSICIAN")
    @DisplayName("8: the dates a suspended series never generated are not planned any more (A1 of CU-07)")
    void aSuspendedSeriesHasNoMoreDates() throws Exception {
        // 02/11 generated and performed on time; the series was then suspended, so 09/11 and 16/11 never come.
        series(3, PHYSICIAN, "SUSPENDED", "P1W", LocalDate.of(2026, 11, 2), 1, 3);
        request(301, PHYSICIAN, "ROUTINE", RX, at(11, 2, 0));
        plannedDate(3, LocalDate.of(2026, 11, 2), 301);
        execution(301, at(11, 4, 9), "RX-1");

        metrics("2026-11-01", "2026-11-30")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.followUps.dueDates").value(1))
                .andExpect(jsonPath("$.followUps.performedOnTime").value(1))
                .andExpect(jsonPath("$.followUps.onTimePercentage").value(100.0));
    }
}
