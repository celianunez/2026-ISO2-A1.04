package es.uclm.sescam.report;

import es.uclm.sescam.audit.api.AuditResult;
import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.common.api.ForbiddenOperationException;
import es.uclm.sescam.common.api.NotFoundException;
import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.common.api.UserRef;
import es.uclm.sescam.execution.api.IExecutionService;
import es.uclm.sescam.notification.api.INotificationService;
import es.uclm.sescam.notification.api.NotificationType;
import es.uclm.sescam.report.api.IReportService;
import es.uclm.sescam.report.api.ReportContent;
import es.uclm.sescam.report.api.ReportRejectedException;
import es.uclm.sescam.report.api.ReportStatus;
import es.uclm.sescam.report.application.ReportService;
import es.uclm.sescam.report.domain.ReportVersion;
import es.uclm.sescam.report.infrastructure.ReportVersionRepository;
import es.uclm.sescam.report.web.PatientHistoryController;
import es.uclm.sescam.report.web.ReportController;
import es.uclm.sescam.request.api.IRequestService;
import es.uclm.sescam.request.api.RequestDto;
import es.uclm.sescam.request.api.RequestStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Bean;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(classes = ReportServiceTest.TestApplication.class,
        properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@AutoConfigureMockMvc
class ReportServiceTest {

    private static final long REQUEST_ID = 7L;
    private static final String PHYSICIAN = "DEMO-PHYSICIAN";
    private static final String PATIENT = "DEMO-PATIENT-001";
    private static final String RESOURCE = "patient/" + PATIENT + "/report/" + REQUEST_ID;
    private static final ReportContent FINDINGS = new ReportContent("Fictitious findings", "");

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EnableMethodSecurity
    @EntityScan(basePackageClasses = ReportVersion.class)
    @EnableJpaRepositories(basePackageClasses = ReportVersionRepository.class)
    @Import({ReportService.class, ReportController.class, PatientHistoryController.class})
    static class TestApplication {

        @Bean
        Clock reportClock() {
            return Clock.fixed(Instant.parse("2026-12-06T10:00:00Z"), ZoneOffset.UTC);
        }
    }

    @Autowired private MockMvc mvc;
    @Autowired private IReportService reports;
    @Autowired private ReportVersionRepository versions;
    @MockitoBean private IRequestService requests;
    @MockitoBean private IExecutionService executions;
    @MockitoBean private INotificationService notifications;
    @MockitoBean private IAuditService audit;

    @BeforeEach
    void prepare() {
        versions.deleteAll();
        signInAs(PHYSICIAN);
        requestIs(RequestStatus.PERFORMED);
    }

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void signsTwoVersionsWithoutOverwritingOrMarkingTheRequestReportedTwice() {
        var firstDraft = reports.saveDraft(REQUEST_ID, FINDINGS);
        var first = reports.sign(firstDraft.reportId(), firstDraft.draftId().orElseThrow(), firstDraft.revision());
        requestIs(RequestStatus.REPORTED);
        var next = reports.saveDraft(REQUEST_ID, new ReportContent("New fictitious findings", "Fictitious conclusion"));

        assertThat(next.version()).isEqualTo(2);
        assertThat(first.findings()).isEqualTo(FINDINGS.findings());
        assertThat(reports.getVersions(REQUEST_ID)).containsExactly(first);
        var second = reports.sign(next.reportId(), next.draftId().orElseThrow(), next.revision());
        assertThat(reports.getVersions(REQUEST_ID)).containsExactly(first, second);
        assertThat(second.status()).isEqualTo(ReportStatus.SIGNED);
        assertThat(second.signerId()).contains(PHYSICIAN);
        verify(requests, times(1)).markReported(REQUEST_ID);
        verify(notifications, times(2)).notify(eq(PATIENT), eq(NotificationType.REPORT_AVAILABLE), anyString());
        verify(audit, times(2)).recordInCurrentTransaction(any(), eq("SIGN"), eq("patient/" + PATIENT + "/report/7"));
    }

    @Test
    void rejectsStaleRevisionsEvenWhenTheDraftIdHasNotChanged() {
        var old = reports.saveDraft(REQUEST_ID, FINDINGS);
        var latest = reports.saveDraft(REQUEST_ID, new ReportContent("Updated fictitious findings", ""));

        assertThat(latest.draftId()).isEqualTo(old.draftId());
        assertThat(latest.revision()).isGreaterThan(old.revision());
        assertThatExceptionOfType(ReportRejectedException.class)
                .isThrownBy(() -> reports.sign(old.reportId(), old.draftId().orElseThrow(), old.revision()))
                .satisfies(error -> assertThat(error.reason()).isEqualTo(ReportRejectedException.Reason.DRAFT_REPLACED));
        assertThat(reports.getReport(REQUEST_ID)).contains(latest);
        verifyNoInteractions(notifications);
    }

    @Test
    void allowsEmptyDraftButRefusesItsSignature() {
        var empty = reports.saveDraft(REQUEST_ID, new ReportContent("", " "));
        assertThatExceptionOfType(ReportRejectedException.class)
                .isThrownBy(() -> reports.sign(empty.reportId(), empty.draftId().orElseThrow(), empty.revision()))
                .satisfies(error -> assertThat(error.reason()).isEqualTo(ReportRejectedException.Reason.EMPTY_DRAFT));
        assertThat(reports.getVersions(REQUEST_ID)).isEmpty();
        verifyNoInteractions(notifications);
    }

    @Test
    void refusesARepeatedSignatureWithoutSendingAnotherNotice() {
        var draft = reports.saveDraft(REQUEST_ID, FINDINGS);
        reports.sign(draft.reportId(), draft.draftId().orElseThrow(), draft.revision());
        requestIs(RequestStatus.REPORTED);

        assertThatExceptionOfType(ReportRejectedException.class)
                .isThrownBy(() -> reports.sign(draft.reportId(), draft.draftId().orElseThrow(), draft.revision()))
                .satisfies(error -> assertThat(error.reason()).isEqualTo(ReportRejectedException.Reason.NO_DRAFT));
        assertThat(reports.getVersions(REQUEST_ID)).hasSize(1);
        verify(notifications).notify(eq(PATIENT), eq(NotificationType.REPORT_AVAILABLE), anyString());
    }

    @Test
    void rejectsDraftAndSignatureForAScheduledRequest() throws Exception {
        requestIs(RequestStatus.SCHEDULED);

        mvc.perform(put("/api/reports/by-request/{id}/draft", REQUEST_ID)
                .with(user(PHYSICIAN).roles("PHYSICIAN")).with(csrf())
                .contentType("application/json").content("{\"findings\":\"Fictitious findings\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.reason").value("REQUEST_NOT_PERFORMED"));
        mvc.perform(post("/api/reports/{id}/sign", REQUEST_ID)
                .with(user(PHYSICIAN).roles("PHYSICIAN")).with(csrf())
                .contentType("application/json").content("{\"draftId\":42,\"expectedRevision\":1}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.reason").value("REQUEST_NOT_PERFORMED"));

        assertThat(versions.count()).isZero();
        verify(requests, never()).markReported(REQUEST_ID);
        verifyNoInteractions(notifications, audit);
    }

    @Test
    void rejectsAndAuditsWritesByAnotherPhysicianWithoutChangingTheDraft() {
        var draft = reports.saveDraft(REQUEST_ID, FINDINGS);
        String otherPhysicianId = "DEMO-OTHER";
        UserRef otherPhysician = new UserRef(otherPhysicianId, otherPhysicianId, Role.PHYSICIAN);
        signInAs(otherPhysicianId);

        assertThatThrownBy(() -> reports.saveDraft(REQUEST_ID, new ReportContent("Rejected change", "")))
                .isInstanceOf(ForbiddenOperationException.class);
        assertThatThrownBy(() -> reports.sign(draft.reportId(), draft.draftId().orElseThrow(), draft.revision()))
                .isInstanceOf(ForbiddenOperationException.class);

        verify(audit).record(otherPhysician, "SAVE_DRAFT", RESOURCE, AuditResult.FAILURE);
        verify(audit).record(otherPhysician, "SIGN", RESOURCE, AuditResult.FAILURE);
        verify(audit, never()).recordInCurrentTransaction(eq(otherPhysician), anyString(), eq(RESOURCE));
        verify(requests, never()).markReported(REQUEST_ID);
        verifyNoInteractions(notifications);
        signInAs(PHYSICIAN);
        assertThat(versions.count()).isEqualTo(1);
        assertThat(reports.getReport(REQUEST_ID)).contains(draft);
        assertThat(reports.getVersions(REQUEST_ID)).isEmpty();
    }

    @Test
    void auditsASuccessfulDraftSaveAndReportRead() {
        var saved = reports.saveDraft(REQUEST_ID, FINDINGS);
        assertThat(reports.getReport(REQUEST_ID)).contains(saved);

        UserRef physician = new UserRef(PHYSICIAN, PHYSICIAN, Role.PHYSICIAN);
        verify(audit).recordInCurrentTransaction(physician, "SAVE_DRAFT", RESOURCE);
        verify(audit).record(physician, "READ", RESOURCE);
    }

    @Test
    void rejectsAndAuditsReadsByAnotherPhysician() {
        reports.saveDraft(REQUEST_ID, FINDINGS);
        requestIs(RequestStatus.REPORTED);
        signInAs("DEMO-OTHER");

        assertThatThrownBy(() -> reports.getReport(REQUEST_ID)).isInstanceOf(ForbiddenOperationException.class);
        assertThatThrownBy(() -> reports.getVersions(REQUEST_ID)).isInstanceOf(ForbiddenOperationException.class);
        verify(audit, times(2)).record(any(), eq("READ"), eq("patient/" + PATIENT + "/report/7"),
                eq(AuditResult.FAILURE));
    }

    @Test
    void distinguishesAnUnknownRequestFromAValidRequestWithoutAReport() {
        assertThat(reports.getReport(REQUEST_ID)).isEmpty();
        assertThat(reports.getVersions(REQUEST_ID)).isEmpty();
        assertThatThrownBy(() -> reports.getReport(8)).isInstanceOf(NotFoundException.class);
    }

    @Test
    void aFailedSuccessAuditRollsBackTheSignature() {
        var draft = reports.saveDraft(REQUEST_ID, FINDINGS);
        doThrow(new IllegalStateException("Fictitious audit failure")).when(audit)
                .recordInCurrentTransaction(any(), eq("SIGN"), anyString());

        assertThatThrownBy(() -> reports.sign(draft.reportId(), draft.draftId().orElseThrow(), draft.revision()))
                .hasMessage("Fictitious audit failure");
        assertThat(reports.getReport(REQUEST_ID)).contains(draft);
        assertThat(reports.getVersions(REQUEST_ID)).isEmpty();
    }

    @Test
    void allReportEndpointsRequireAPhysicianSession() throws Exception {
        SecurityContextHolder.clearContext();
        List<MockHttpServletRequestBuilder> calls = List.of(
                get("/api/reports/requests"), get("/api/reports/by-request/7"),
                get("/api/reports/by-request/7/versions"),
                put("/api/reports/by-request/7/draft").contentType("application/json").content("{}"),
                post("/api/reports/7/sign").contentType("application/json")
                        .content("{\"draftId\":42,\"expectedRevision\":1}"));
        for (MockHttpServletRequestBuilder call : calls) {
            mvc.perform(call.with(csrf())).andExpect(status().isUnauthorized());
            mvc.perform(call.with(user("DEMO-PATIENT").roles("PATIENT")).with(csrf()))
                    .andExpect(status().isForbidden());
        }
        assertThat(versions.count()).isZero();
        verifyNoInteractions(requests, notifications, audit, executions);
    }

    @Test
    void reportReadAndStaleSignatureUseTheClientHttpContract() throws Exception {
        var old = reports.saveDraft(REQUEST_ID, FINDINGS);
        var latest = reports.saveDraft(REQUEST_ID, new ReportContent("Updated fictitious findings", ""));
        when(executions.getExecution(REQUEST_ID)).thenReturn(Optional.empty());

        mvc.perform(get("/api/reports/by-request/7").with(user(PHYSICIAN).roles("PHYSICIAN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.report.revision").value(latest.revision()))
                .andExpect(jsonPath("$.report.status").value("DRAFT"));
        mvc.perform(post("/api/reports/7/sign").with(user(PHYSICIAN).roles("PHYSICIAN")).with(csrf())
                .contentType("application/json")
                .content("{\"draftId\":" + old.draftId().orElseThrow()
                        + ",\"expectedRevision\":" + old.revision() + "}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.reason").value("DRAFT_REPLACED"));
        signInAs(PHYSICIAN);
        assertThat(reports.getReport(REQUEST_ID)).contains(latest);
        verifyNoInteractions(notifications);
    }

    private void requestIs(RequestStatus status) {
        when(requests.findById(REQUEST_ID)).thenReturn(Optional.of(new RequestDto(REQUEST_ID, PATIENT,
                "RX-THORAX", "Fictitious indication", "Fictitious justification", "ROUTINE", status,
                PHYSICIAN, Instant.parse("2026-12-06T09:00:00Z"))));
    }

    private static void signInAs(String physician) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                physician, null, AuthorityUtils.createAuthorityList("ROLE_PHYSICIAN")));
    }
}
