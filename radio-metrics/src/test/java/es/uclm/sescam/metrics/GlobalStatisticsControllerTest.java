package es.uclm.sescam.metrics;

import es.uclm.sescam.audit.api.AuditEntryDto;
import es.uclm.sescam.audit.api.AuditQuery;
import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.common.api.Role;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * CU-22-S (#264) through {@code GET /api/metrics/global} and {@code GET /api/metrics/global/export}: the figures of the
 * hand calculation, the empty period (A1), the invalid period (E1), the permissions and the audit (E2, D-10).
 */
class GlobalStatisticsControllerTest extends MetricsTestSupport {

    private static final String URL = "/api/metrics/global";
    private static final String EXPORT = URL + "/export";
    private static final String ADMINISTRATOR = "admin01";

    @Autowired
    private IAuditService audit;

    @BeforeEach
    void catalogue() {
        catalogueAndLevels();
    }

    /**
     * The data of the hand calculation, 01/12 to 10/12:
     * <ul>
     *   <li>requests prescribed: two RX and one CT (three); another one before and another one after the period;</li>
     *   <li>appointments booked: two RX and two CT (four), the last one at 23:59 of the last day;</li>
     *   <li>performed tests: one RX and one CT (two); request 1 is performed twice but counts once, and request 4 has
     *       its first execution before the period, so its later one does not count;</li>
     *   <li>active users: {@code u-phys} (twice, same role), {@code u-mixed} with two roles and {@code u-admin} with a
     *       failed action: three distinct users and rows that add up to four (D-66). The {@code anonymous} entry, the
     *       {@code system} timer and the entries outside the period never count.</li>
     * </ul>
     */
    private void handCalculationData() {
        request(1, PHYSICIAN, "URGENT", RX, at(12, 1, 9));
        request(2, PHYSICIAN, "ROUTINE", RX, at(12, 2, 9));
        request(3, PHYSICIAN, "ROUTINE", CT, at(12, 3, 9));
        request(4, PHYSICIAN, "ROUTINE", CT, at(11, 25, 9));
        request(5, PHYSICIAN, "ROUTINE", RX, at(12, 11, 0));

        appointment(1, RX, at(12, 1, 10));
        appointment(2, RX, at(12, 5, 10));
        appointment(3, CT, at(12, 2, 10));
        appointment(3, CT, at(12, 10, 23).plusMinutes(59));
        appointment(4, RX, at(11, 30, 10));
        appointment(5, RX, at(12, 11, 0));

        execution(1, at(12, 1, 12), "RX-1");
        execution(1, at(12, 3, 12), "RX-1");
        execution(3, at(12, 5, 12), "CT-1");
        execution(4, at(11, 30, 12), "CT-1");
        execution(4, at(12, 10, 12), "CT-1");

        auditEntry(at(12, 1, 9), "u-phys", "PHYSICIAN", "READ", "SUCCESS");
        auditEntry(at(12, 2, 9), "u-phys", "PHYSICIAN", "LOGIN", "FAILURE");
        auditEntry(at(12, 3, 9), "u-mixed", "PHYSICIAN", "READ", "SUCCESS");
        auditEntry(at(12, 4, 9), "u-mixed", "ADMISSIONS", "UPDATE", "SUCCESS");
        auditEntry(at(12, 5, 9), "u-admin", "ADMINISTRATOR", "CREATE", "FAILURE");
        auditEntry(at(12, 6, 9), "anonymous", null, "LOGIN", "FAILURE");
        auditEntry(at(12, 7, 9), "system", null, "CREATE", "SUCCESS");
        auditEntry(at(11, 30, 9), "u-old", "PATIENT", "READ", "SUCCESS");
        auditEntry(at(12, 11, 0), "u-late", "PATIENT", "READ", "SUCCESS");
    }

    private ResultActions statistics(String from, String to) throws Exception {
        return mvc.perform(get(URL).param("from", from).param("to", to));
    }

    @Test
    @WithMockUser(username = ADMINISTRATOR, roles = "ADMINISTRATOR")
    @DisplayName("1: the totals and the breakdowns match the hand calculation (acceptance criterion 1)")
    void matchesTheHandCalculation() throws Exception {
        handCalculationData();

        statistics("2026-12-01", "2026-12-10")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.period.from").value("2026-12-01"))
                .andExpect(jsonPath("$.period.to").value("2026-12-10"))
                .andExpect(jsonPath("$.activeUsers").value(3))
                .andExpect(jsonPath("$.requests").value(3))
                .andExpect(jsonPath("$.appointments").value(4))
                .andExpect(jsonPath("$.performedTests").value(2))
                .andExpect(jsonPath("$.byTestType.length()").value(2))
                .andExpect(jsonPath("$.byTestType[0].testTypeCode").value(CT))
                .andExpect(jsonPath("$.byTestType[0].requests").value(1))
                .andExpect(jsonPath("$.byTestType[0].appointments").value(2))
                .andExpect(jsonPath("$.byTestType[0].performedTests").value(1))
                .andExpect(jsonPath("$.byTestType[1].testTypeCode").value(RX))
                .andExpect(jsonPath("$.byTestType[1].requests").value(2))
                .andExpect(jsonPath("$.byTestType[1].appointments").value(2))
                .andExpect(jsonPath("$.byTestType[1].performedTests").value(1))
                .andExpect(jsonPath("$.byRole.length()").value(3))
                .andExpect(jsonPath("$.byRole[0].role").value("PHYSICIAN"))
                .andExpect(jsonPath("$.byRole[0].activeUsers").value(2))
                .andExpect(jsonPath("$.byRole[1].role").value("ADMISSIONS"))
                .andExpect(jsonPath("$.byRole[1].activeUsers").value(1))
                .andExpect(jsonPath("$.byRole[2].role").value("ADMINISTRATOR"))
                .andExpect(jsonPath("$.byRole[2].activeUsers").value(1));
    }

    @Test
    @WithMockUser(username = ADMINISTRATOR, roles = "ADMINISTRATOR")
    @DisplayName("2: a period without activity gives zero counts and empty breakdowns, not an error (A1)")
    void anEmptyPeriodGivesEmptyStatistics() throws Exception {
        handCalculationData();

        statistics("2026-10-01", "2026-10-31")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activeUsers").value(0))
                .andExpect(jsonPath("$.requests").value(0))
                .andExpect(jsonPath("$.appointments").value(0))
                .andExpect(jsonPath("$.performedTests").value(0))
                .andExpect(jsonPath("$.byTestType.length()").value(0))
                .andExpect(jsonPath("$.byRole.length()").value(0));
    }

    @Test
    @WithMockUser(username = ADMINISTRATOR, roles = "ADMINISTRATOR")
    @DisplayName("3: only the actions of the period and the user ids with a role count (D-66)")
    void countsOnlyTheActionsOfThePeriodWithARole() throws Exception {
        handCalculationData();

        statistics("2026-12-01", "2026-12-01")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activeUsers").value(1))
                .andExpect(jsonPath("$.byRole.length()").value(1))
                .andExpect(jsonPath("$.byRole[0].role").value("PHYSICIAN"));
    }

    @Test
    @WithMockUser(username = ADMINISTRATOR, roles = "ADMINISTRATOR")
    @DisplayName("4: an end before the start or 367 days is 400 on the field to; 366 days are accepted (E1)")
    void rejectsAnInvalidPeriod() throws Exception {
        statistics("2026-12-10", "2026-12-09")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("bad_request"))
                .andExpect(jsonPath("$.field").value("to"));
        statistics("2025-12-11", "2026-12-12")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.field").value("to"));
        statistics("2025-12-12", "2026-12-12")
                .andExpect(status().isOk());
        statistics("not-a-date", "2026-12-12")
                .andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(username = ADMINISTRATOR, roles = "ADMINISTRATOR")
    @DisplayName("without dates, the period is the last 30 days up to today")
    void theDefaultPeriodIsTheLast30Days() throws Exception {
        mvc.perform(get(URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.period.from").value("2026-11-13"))
                .andExpect(jsonPath("$.period.to").value("2026-12-12"));
    }

    @Test
    @DisplayName("5: without a session the answer is 401 (E2)")
    void withoutASessionIs401() throws Exception {
        statistics("2026-12-01", "2026-12-10").andExpect(status().isUnauthorized());
        mvc.perform(get(EXPORT).param("from", "2026-12-01").param("to", "2026-12-10"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(username = "physician01", roles = "PHYSICIAN")
    @DisplayName("5: a user without the administrator role gets 403 (E2)")
    void anotherRoleIs403() throws Exception {
        statistics("2026-12-01", "2026-12-10").andExpect(status().isForbidden());
        mvc.perform(get(EXPORT).param("from", "2026-12-01").param("to", "2026-12-10"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = ADMINISTRATOR, roles = "ADMINISTRATOR")
    @DisplayName("6: each consultation is audited with the administrator and the period (D-10)")
    void theConsultationIsAudited() throws Exception {
        String resource = "metrics/global/2026-09-01/2026-09-30";

        statistics("2026-09-01", "2026-09-30").andExpect(status().isOk());

        List<AuditEntryDto> entries = audit.query(new AuditQuery(ADMINISTRATOR, null, null, resource));
        assertThat(entries).hasSize(1);
        assertThat(entries.get(0).action()).isEqualTo("READ");
        assertThat(entries.get(0).role()).contains(Role.ADMINISTRATOR);
        assertThat(entries.get(0).resource()).isEqualTo(resource);
    }

    @Test
    @WithMockUser(username = ADMINISTRATOR, roles = "ADMINISTRATOR")
    @DisplayName("6: the export is audited as a download, apart from a consultation (D-10)")
    void theExportIsAuditedApartFromTheConsultation() throws Exception {
        String consultation = "metrics/global/2026-09-01/2026-09-30";
        String download = "metrics/global/export/2026-09-01/2026-09-30";

        mvc.perform(get(EXPORT).param("from", "2026-09-01").param("to", "2026-09-30"))
                .andExpect(status().isOk());

        List<AuditEntryDto> entries = audit.query(new AuditQuery(ADMINISTRATOR, null, null, download));
        assertThat(entries).hasSize(1);
        assertThat(entries.get(0).action()).isEqualTo("READ");
        assertThat(entries.get(0).role()).contains(Role.ADMINISTRATOR);
        assertThat(audit.query(new AuditQuery(ADMINISTRATOR, null, null, consultation))).isEmpty();
    }

    @Test
    @WithMockUser(username = ADMINISTRATOR, roles = "ADMINISTRATOR")
    @DisplayName("7: the CSV export holds the same figures as the screen and no personal data (acceptance criterion 2)")
    void theExportHoldsTheSameFiguresAndNoPersonalData() throws Exception {
        handCalculationData();

        mvc.perform(get(EXPORT).param("from", "2026-12-01").param("to", "2026-12-10"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.parseMediaType("text/csv;charset=UTF-8")))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        containsString("global-statistics-2026-12-01-2026-12-10.csv")))
                .andExpect(content().string("""
                        Kind,Metric,Scope,Value
                        Total,Active users,,3
                        Total,Requests,,3
                        Total,Appointments,,4
                        Total,Performed tests,,2
                        TestType,Requests,CT-HEAD,1
                        TestType,Appointments,CT-HEAD,2
                        TestType,Performed tests,CT-HEAD,1
                        TestType,Requests,RX-THORAX,2
                        TestType,Appointments,RX-THORAX,2
                        TestType,Performed tests,RX-THORAX,1
                        Role,Active users,PHYSICIAN,2
                        Role,Active users,ADMISSIONS,1
                        Role,Active users,ADMINISTRATOR,1
                        """));
    }

    @Test
    @WithMockUser(username = ADMINISTRATOR, roles = "ADMINISTRATOR")
    @DisplayName("8: an invalid period and an unknown format are 400 (E1)")
    void theExportRejectsAnInvalidPeriodAndAnUnknownFormat() throws Exception {
        mvc.perform(get(EXPORT).param("from", "2026-12-10").param("to", "2026-12-09"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.field").value("to"));
        mvc.perform(get(EXPORT).param("from", "2026-12-01").param("to", "2026-12-10").param("format", "PDF"))
                .andExpect(status().isBadRequest());
    }
}
