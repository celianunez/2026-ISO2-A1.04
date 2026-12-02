package es.uclm.sescam.request;

import es.uclm.sescam.audit.api.AuditEntryDto;
import es.uclm.sescam.audit.api.AuditQuery;
import es.uclm.sescam.audit.api.AuditResult;
import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.request.domain.DiagnosticRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * D-10: every read of clinical data is audited. Each request returned by the physician list, the pending list of
 * admissions and the internal lookup leaves one {@code READ} entry with the authenticated user and the same resource
 * as the writes ({@code patient/<patientId>/request/<id>}).
 */
class RequestReadAuditTest extends RequestTestSupport {

    @Test
    @DisplayName("D-10 the physician list audits one READ per returned request, by the physician")
    void thePhysicianListAuditsEachReturnedRequest() throws Exception {
        DiagnosticRequest first = store(PATIENT, "URGENT", PHYSICIAN, NOW.minusSeconds(200), false);
        DiagnosticRequest second = store(OTHER_PATIENT, "ROUTINE", PHYSICIAN, NOW.minusSeconds(100), true);
        DiagnosticRequest notMine = store(PATIENT, "URGENT", OTHER_PHYSICIAN, NOW, false);

        mvc.perform(get(BASE).with(physician())).andExpect(status().isOk());

        assertThat(reads()).extracting(AuditEntryDto::resource)
                .containsExactlyInAnyOrder(resourceOf(first), resourceOf(second));
        assertThat(reads()).allSatisfy(entry -> {
            assertThat(entry.userId()).isEqualTo(PHYSICIAN);
            assertThat(entry.role()).contains(Role.PHYSICIAN);
            assertThat(entry.result()).isEqualTo(AuditResult.SUCCESS);
        });
        assertThat(reads()).extracting(AuditEntryDto::resource).doesNotContain(resourceOf(notMine));
    }

    @Test
    @DisplayName("D-10 a filtered physician list only audits the requests it returns")
    void aFilteredListOnlyAuditsWhatItReturns() throws Exception {
        DiagnosticRequest urgent = store(PATIENT, "URGENT", PHYSICIAN, NOW.minusSeconds(200), false);
        store(PATIENT, "ROUTINE", PHYSICIAN, NOW.minusSeconds(100), false);

        mvc.perform(get(BASE + "?priority=URGENT").with(physician())).andExpect(status().isOk());

        assertThat(reads()).extracting(AuditEntryDto::resource).containsExactly(resourceOf(urgent));
    }

    @Test
    @DisplayName("D-10 the pending list audits one READ per returned request, by admissions")
    void thePendingListAuditsEachReturnedRequest() throws Exception {
        DiagnosticRequest urgent = store(PATIENT, "URGENT", PHYSICIAN, NOW.minusSeconds(200), false);
        DiagnosticRequest routine = store(OTHER_PATIENT, "ROUTINE", OTHER_PHYSICIAN, NOW.minusSeconds(100), false);
        DiagnosticRequest scheduled = store(PATIENT, "URGENT", PHYSICIAN, NOW, true);

        mvc.perform(get(BASE + "/pending").with(admissions())).andExpect(status().isOk());

        assertThat(reads()).extracting(AuditEntryDto::resource)
                .containsExactlyInAnyOrder(resourceOf(urgent), resourceOf(routine))
                .doesNotContain(resourceOf(scheduled));
        assertThat(reads()).allSatisfy(entry -> {
            assertThat(entry.userId()).isEqualTo(ADMISSIONS);
            assertThat(entry.role()).contains(Role.ADMISSIONS);
        });
    }

    @Test
    @DisplayName("D-10 the internal lookup audits a READ when it finds the request, and nothing when it does not")
    void theInternalLookupAuditsAFoundRequest() {
        DiagnosticRequest request = store(PATIENT, "URGENT", PHYSICIAN, NOW, false);
        authenticate(ADMISSIONS, "ADMISSIONS");

        assertThat(service.findById(request.getId())).isPresent();
        assertThat(service.findById(9_999L)).isEmpty();

        assertThat(reads()).singleElement().satisfies(entry -> {
            assertThat(entry.resource()).isEqualTo(resourceOf(request));
            assertThat(entry.userId()).isEqualTo(ADMISSIONS);
            assertThat(entry.role()).contains(Role.ADMISSIONS);
        });
    }

    @Test
    @DisplayName("D-10 an empty list audits nothing")
    void anEmptyListAuditsNothing() throws Exception {
        mvc.perform(get(BASE).with(physician())).andExpect(status().isOk());
        mvc.perform(get(BASE + "/pending").with(admissions())).andExpect(status().isOk());

        assertThat(reads()).isEmpty();
    }

    private List<AuditEntryDto> reads() {
        return audit.query(new AuditQuery(null, null, null, null, "READ", null));
    }

    private static String resourceOf(DiagnosticRequest request) {
        return "patient/" + request.getPatientId() + "/request/" + request.getId();
    }
}
