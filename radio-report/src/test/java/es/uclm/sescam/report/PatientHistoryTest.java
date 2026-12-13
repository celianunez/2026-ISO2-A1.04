package es.uclm.sescam.report;

import es.uclm.sescam.audit.api.AuditResult;
import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.common.api.ForbiddenOperationException;
import es.uclm.sescam.common.api.NotFoundException;
import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.common.api.UserRef;
import es.uclm.sescam.execution.api.IExecutionService;
import es.uclm.sescam.notification.api.INotificationService;
import es.uclm.sescam.report.api.HistoryFilter;
import es.uclm.sescam.report.api.IReportService;
import es.uclm.sescam.report.api.ReportContent;
import es.uclm.sescam.report.domain.ReportVersion;
import es.uclm.sescam.report.infrastructure.ReportVersionRepository;
import es.uclm.sescam.request.api.IRequestService;
import es.uclm.sescam.request.api.RequestDto;
import es.uclm.sescam.request.api.RequestOwnershipDto;
import es.uclm.sescam.request.api.RequestStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(classes = ReportServiceTest.TestApplication.class,
        properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@AutoConfigureMockMvc
class PatientHistoryTest {

    private static final String HISTORY = "/api/reports/patient/history";
    private static final String PATIENT = "DEMO-PATIENT-001";
    private static final String OTHER_PATIENT = "DEMO-PATIENT-002";
    private static final String PHYSICIAN = "DEMO-PHYSICIAN";
    private static final String CHEST = "RX-THORAX";
    private static final String ABDOMEN = "US-ABD";
    private static final Instant SIGNED_AT = Instant.parse("2026-12-08T11:30:00Z");
    private static final LocalDate EARLIER = LocalDate.of(2026, 12, 4);
    private static final LocalDate LATER = LocalDate.of(2026, 12, 7);
    private static final UserRef PATIENT_ACTOR = new UserRef(PATIENT, PATIENT, Role.PATIENT);

    @Autowired private MockMvc mvc;
    @Autowired private IReportService reports;
    @Autowired private ReportVersionRepository versions;
    @MockitoBean private IRequestService requests;
    @MockitoBean private IExecutionService executions;
    @MockitoBean private INotificationService notifications;
    @MockitoBean private IAuditService audit;

    @BeforeEach
    void clearReports() {
        versions.deleteAll();
    }

    @Test
    void mixedRoleHistoryUsesExecutionDatesAndShowsOnlyEligibleTests() throws Exception {
        var old = request(41, PATIENT, ABDOMEN, RequestStatus.REPORTED);
        var recent = request(83, PATIENT, CHEST, RequestStatus.PERFORMED);
        var scheduled = request(85, PATIENT, CHEST, RequestStatus.SCHEDULED);
        var missingExecution = request(86, PATIENT, CHEST, RequestStatus.PERFORMED);
        var foreign = request(90, OTHER_PATIENT, CHEST, RequestStatus.PERFORMED);
        when(requests.findMyRequestsAsPatient()).thenReturn(List.of(old, scheduled, missingExecution, foreign, recent));
        when(executions.getPerformedOnForPatient(41)).thenReturn(Optional.of(EARLIER));
        when(executions.getPerformedOnForPatient(83)).thenReturn(Optional.of(LATER));
        storeVersion(41, 1, "Signed findings", true);

        mvc.perform(get(HISTORY).with(user(PATIENT).roles("PHYSICIAN", "PATIENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].requestId").value(83))
                .andExpect(jsonPath("$[0].performedOn").value(LATER.toString()))
                .andExpect(jsonPath("$[0].report").value("PENDING"))
                .andExpect(jsonPath("$[1].requestId").value(41))
                .andExpect(jsonPath("$[1].report").value("AVAILABLE"));
        verify(audit).record(PATIENT_ACTOR, "READ", "patient/" + PATIENT + "/report/history");
    }

    @Test
    void filtersAreInclusiveAndCanBeCombined() throws Exception {
        when(requests.findMyRequestsAsPatient()).thenReturn(List.of(
                request(41, PATIENT, ABDOMEN, RequestStatus.REPORTED),
                request(83, PATIENT, CHEST, RequestStatus.PERFORMED)));
        when(executions.getPerformedOnForPatient(41)).thenReturn(Optional.of(EARLIER));
        when(executions.getPerformedOnForPatient(83)).thenReturn(Optional.of(LATER));

        mvc.perform(get(HISTORY).param("from", EARLIER.toString()).param("to", EARLIER.toString())
                        .param("testTypeCode", ABDOMEN).with(user(PATIENT).roles("PATIENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].requestId").value(41));
        mvc.perform(get(HISTORY).param("testTypeCode", "MR-KNEE").with(user(PATIENT).roles("PATIENT")))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void emptyHistoryAndReversedDatesHaveDistinctResponses() throws Exception {
        mvc.perform(get(HISTORY).with(user(PATIENT).roles("PATIENT")))
                .andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
        mvc.perform(get(HISTORY).param("from", LATER.toString()).param("to", EARLIER.toString())
                        .with(user(PATIENT).roles("PATIENT")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.field").value("to"));
    }

    @Test
    void detailReturnsOnlyTheLatestSignedPatientFieldsAndAuditsTheRead() throws Exception {
        givenOwnPerformedRequest(41);
        storeVersion(41, 1, "Older signed findings", true);
        storeVersion(41, 2, "Latest signed findings", true);
        storeVersion(41, 3, "Private draft findings", false);

        mvc.perform(get(HISTORY + "/41").with(user(PATIENT).roles("PATIENT", "PHYSICIAN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(6))
                .andExpect(jsonPath("$.requestId").value(41))
                .andExpect(jsonPath("$.version").value(2))
                .andExpect(jsonPath("$.findings").value("Latest signed findings"))
                .andExpect(jsonPath("$.conclusion").value("Fictitious conclusion"))
                .andExpect(jsonPath("$.signerId").value(PHYSICIAN))
                .andExpect(jsonPath("$.signedAt").value(SIGNED_AT.toString()));
        verify(requests, never()).findById(41);
        verify(audit).record(PATIENT_ACTOR, "READ", "patient/" + PATIENT + "/report/41");
    }

    @Test
    void draftOnlyReportIsPendingAndTheReadIsAudited() throws Exception {
        givenOwnPerformedRequest(83);
        storeVersion(83, 1, "Private draft findings", false);

        mvc.perform(get(HISTORY + "/83").with(user(PATIENT).roles("PATIENT")))
                .andExpect(status().isNoContent());
        verify(audit).record(PATIENT_ACTOR, "READ", "patient/" + PATIENT + "/report/83");
    }

    @Test
    @WithMockUser(username = PATIENT, roles = {"PHYSICIAN", "PATIENT"})
    void foreignReportIsDeniedAndAuditedBeforeExecutionIsLookedUp() {
        when(requests.findOwnership(41)).thenReturn(Optional.of(
                new RequestOwnershipDto(41, OTHER_PATIENT, PHYSICIAN, RequestStatus.REPORTED)));

        assertThatThrownBy(() -> reports.getPatientReport(41)).isInstanceOf(ForbiddenOperationException.class);
        verify(audit).record(PATIENT_ACTOR, "READ", "patient/" + OTHER_PATIENT + "/report/41", AuditResult.FAILURE);
        verify(requests, never()).findById(41);
        verifyNoInteractions(executions);
    }

    @Test
    @WithMockUser(username = PATIENT, roles = "PATIENT")
    void unknownScheduledAndMissingExecutionAreNotFound() {
        when(requests.findOwnership(41)).thenReturn(Optional.of(
                new RequestOwnershipDto(41, PATIENT, PHYSICIAN, RequestStatus.SCHEDULED)));
        when(requests.findOwnership(83)).thenReturn(Optional.of(
                new RequestOwnershipDto(83, PATIENT, PHYSICIAN, RequestStatus.PERFORMED)));
        for (long id : List.of(41L, 83L, 90L)) {
            assertThatThrownBy(() -> reports.getPatientReport(id)).isInstanceOf(NotFoundException.class);
            verify(audit).record(PATIENT_ACTOR, "READ", "patient/" + PATIENT + "/report/" + id, AuditResult.FAILURE);
        }
    }

    @Test
    @WithMockUser(username = PHYSICIAN, roles = "PHYSICIAN")
    void serviceRequiresThePatientRoleIndependentlyOfHttp() {
        assertThatThrownBy(() -> reports.getPatientHistory(HistoryFilter.all()))
                .isInstanceOf(ForbiddenOperationException.class);
        assertThatThrownBy(() -> reports.getPatientReport(41)).isInstanceOf(ForbiddenOperationException.class);
        verifyNoInteractions(requests, executions);
    }

    @Test
    void bothEndpointsRequireASignedInPatient() throws Exception {
        for (String path : List.of(HISTORY, HISTORY + "/41")) {
            mvc.perform(get(path).accept(MediaType.APPLICATION_JSON)).andExpect(status().isUnauthorized());
            mvc.perform(get(path).with(user(PHYSICIAN).roles("PHYSICIAN"))).andExpect(status().isForbidden());
        }
    }

    private void givenOwnPerformedRequest(long id) {
        when(requests.findOwnership(id)).thenReturn(Optional.of(
                new RequestOwnershipDto(id, PATIENT, PHYSICIAN, RequestStatus.PERFORMED)));
        when(executions.getPerformedOnForPatient(id)).thenReturn(Optional.of(EARLIER));
    }

    private void storeVersion(long requestId, int number, String findings, boolean signed) {
        var version = new ReportVersion(requestId, number);
        version.save(new ReportContent(findings, "Fictitious conclusion"), SIGNED_AT);
        versions.saveAndFlush(version);
        if (signed) {
            var dto = version.toDto();
            assertThat(dto.draftId()).isPresent();
            version.sign(dto.draftId().orElseThrow(), dto.revision(), PHYSICIAN, SIGNED_AT);
            versions.saveAndFlush(version);
        }
    }

    private static RequestDto request(long id, String patient, String type, RequestStatus status) {
        return new RequestDto(id, patient, type, "Fictitious indication", "Fictitious justification", "ROUTINE",
                status, PHYSICIAN, SIGNED_AT);
    }
}
