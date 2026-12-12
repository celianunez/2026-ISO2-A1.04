package es.uclm.sescam.report;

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
import es.uclm.sescam.report.api.ReportDto;
import es.uclm.sescam.report.api.ReportRejectedException;
import es.uclm.sescam.report.api.ReportStatus;
import es.uclm.sescam.request.api.IRequestService;
import es.uclm.sescam.request.api.RequestDto;
import es.uclm.sescam.request.api.RequestStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@SpringBootTest(classes = ReportServiceTest.TestApplication.class,
        properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@WithMockUser(username = ReportServiceContractTest.PHYSICIAN, roles = "PHYSICIAN")
class ReportServiceContractTest {

    static final String PHYSICIAN = "DEMO-PHYSICIAN";
    private static final String PATIENT = "DEMO-PATIENT-001";
    private static final UserRef PHYSICIAN_ACTOR = new UserRef(PHYSICIAN, PHYSICIAN, Role.PHYSICIAN);
    private static final ReportContent FINDINGS = new ReportContent("Fictitious findings", "");

    @Autowired private IReportService reports;
    @MockitoBean private IRequestService requests;
    @MockitoBean private IExecutionService executions;
    @MockitoBean private INotificationService notifications;
    @MockitoBean private IAuditService audit;

    @Test
    void currentReportPrefersTheDraftAndOtherwiseReturnsTheLastSignature() {
        long requestId = 101;
        givenRequest(requestId, RequestStatus.PERFORMED, PHYSICIAN);

        assertThat(reports.getReport(requestId)).isEmpty();
        var draft = reports.saveDraft(requestId, FINDINGS);
        assertThat(reports.getReport(requestId)).contains(draft);
        var signed = sign(draft);
        assertThat(reports.getReport(requestId)).contains(signed);

        givenRequest(requestId, RequestStatus.REPORTED, PHYSICIAN);
        var newer = reports.saveDraft(requestId, new ReportContent("New fictitious findings", ""));
        assertThat(reports.getReport(requestId)).contains(newer);
    }

    @Test
    void historyContainsOnlySignedVersionsInAscendingOrder() {
        long requestId = 102;
        givenRequest(requestId, RequestStatus.PERFORMED, PHYSICIAN);
        var draft = reports.saveDraft(requestId, FINDINGS);
        assertThat(reports.getVersions(requestId)).isEmpty();
        var first = sign(draft);

        givenRequest(requestId, RequestStatus.REPORTED, PHYSICIAN);
        var second = sign(reports.saveDraft(requestId, new ReportContent("Second fictitious version", "")));
        var thirdDraft = reports.saveDraft(requestId, new ReportContent("Unpublished findings", ""));
        assertThat(thirdDraft.version()).isEqualTo(3);
        assertThat(reports.getVersions(requestId)).containsExactly(first, second)
                .allSatisfy(version -> assertThat(version.status()).isEqualTo(ReportStatus.SIGNED));
    }

    @Test
    void everyDraftSaveChangesItsRevisionWithoutPublishingIt() {
        long requestId = 103;
        givenRequest(requestId, RequestStatus.PERFORMED, PHYSICIAN);
        var first = reports.saveDraft(requestId, new ReportContent("", ""));
        var revised = reports.saveDraft(requestId, FINDINGS);

        assertThat(first.status()).isEqualTo(ReportStatus.DRAFT);
        assertThat(first.version()).isEqualTo(1);
        assertThat(revised.draftId()).isEqualTo(first.draftId()).isPresent();
        assertThat(revised.revision()).isGreaterThan(first.revision());
        assertThat(reports.getVersions(requestId)).isEmpty();
        verify(requests, never()).markReported(requestId);
        verifyNoInteractions(notifications);
    }

    @Test
    void signsTheReviewedRevisionAndMarksTheRequestReportedOnlyOnce() {
        long requestId = 104;
        givenRequest(requestId, RequestStatus.PERFORMED, PHYSICIAN);
        var old = reports.saveDraft(requestId, FINDINGS);
        var reviewed = reports.saveDraft(requestId, new ReportContent("Revised fictitious findings", ""));

        assertThatExceptionOfType(ReportRejectedException.class).isThrownBy(() -> sign(old))
                .satisfies(error -> assertThat(error.reason()).isEqualTo(ReportRejectedException.Reason.DRAFT_REPLACED));
        verifyNoInteractions(notifications);
        String resource = reportResource(requestId);
        verify(audit, never()).recordInCurrentTransaction(PHYSICIAN_ACTOR, "SIGN", resource);
        var signed = sign(reviewed);
        verify(audit).recordInCurrentTransaction(PHYSICIAN_ACTOR, "SIGN", resource);
        assertThat(signed.status()).isEqualTo(ReportStatus.SIGNED);
        assertThat(signed.revision()).isEqualTo(reviewed.revision());
        assertThat(signed.signerId()).contains(PHYSICIAN);
        assertThat(signed.signedAt()).contains(Instant.parse("2026-12-06T10:00:00Z"));

        givenRequest(requestId, RequestStatus.REPORTED, PHYSICIAN);
        assertThatExceptionOfType(ReportRejectedException.class).isThrownBy(() -> sign(reviewed))
                .satisfies(error -> assertThat(error.reason()).isEqualTo(ReportRejectedException.Reason.NO_DRAFT));
        verify(audit).recordInCurrentTransaction(PHYSICIAN_ACTOR, "SIGN", resource);
        sign(reports.saveDraft(requestId, FINDINGS));

        verify(audit, times(2)).recordInCurrentTransaction(PHYSICIAN_ACTOR, "SIGN", resource);
        verify(requests).markReported(requestId);
        verify(notifications, times(2)).notify(eq(PATIENT), eq(NotificationType.REPORT_AVAILABLE), anyString());
    }

    @Test
    void markReportedFailureLeavesTheReviewedDraftUnsigned() {
        long requestId = 108;
        givenRequest(requestId, RequestStatus.PERFORMED, PHYSICIAN);
        var draft = reports.saveDraft(requestId, FINDINGS);
        var failure = new IllegalStateException("Fictitious request status failure");
        doThrow(failure).when(requests).markReported(requestId);

        assertThatThrownBy(() -> sign(draft)).isSameAs(failure);
        assertThat(reports.getReport(requestId)).contains(draft);
        assertThat(reports.getVersions(requestId)).isEmpty();
        verifyNoInteractions(notifications);
        verify(audit, never()).recordInCurrentTransaction(PHYSICIAN_ACTOR, "SIGN", reportResource(requestId));
    }

    @Test
    void notificationFailureLeavesTheReviewedDraftUnsigned() {
        long requestId = 109;
        givenRequest(requestId, RequestStatus.PERFORMED, PHYSICIAN);
        var draft = reports.saveDraft(requestId, FINDINGS);
        var failure = new IllegalStateException("Fictitious report notification failure");
        doThrow(failure).when(notifications).notify(eq(PATIENT), eq(NotificationType.REPORT_AVAILABLE), anyString());

        assertThatThrownBy(() -> sign(draft)).isSameAs(failure);
        assertThat(reports.getReport(requestId)).contains(draft);
        assertThat(reports.getVersions(requestId)).isEmpty();
        verify(requests).markReported(requestId);
        verify(audit, never()).recordInCurrentTransaction(PHYSICIAN_ACTOR, "SIGN", reportResource(requestId));
    }

    @Test
    void rejectsSigningAnEmptyDraftAndWritingAnUnperformedRequest() {
        long requestId = 105;
        givenRequest(requestId, RequestStatus.PERFORMED, PHYSICIAN);
        var empty = reports.saveDraft(requestId, new ReportContent("", ""));
        assertThatExceptionOfType(ReportRejectedException.class).isThrownBy(() -> sign(empty))
                .satisfies(error -> assertThat(error.reason()).isEqualTo(ReportRejectedException.Reason.EMPTY_DRAFT));

        givenRequest(requestId, RequestStatus.SCHEDULED, PHYSICIAN);
        assertThatExceptionOfType(ReportRejectedException.class)
                .isThrownBy(() -> reports.saveDraft(requestId, FINDINGS))
                .satisfies(error -> assertThat(error.reason())
                        .isEqualTo(ReportRejectedException.Reason.REQUEST_NOT_PERFORMED));
        assertThatExceptionOfType(ReportRejectedException.class).isThrownBy(() -> sign(empty))
                .satisfies(error -> assertThat(error.reason())
                        .isEqualTo(ReportRejectedException.Reason.REQUEST_NOT_PERFORMED));
        verifyNoInteractions(notifications);
    }

    @Test
    void allOperationsRejectForeignOrUnknownRequestsAndUnknownReports() {
        long foreignId = 106;
        givenRequest(foreignId, RequestStatus.REPORTED, "DEMO-OTHER");
        assertThatThrownBy(() -> reports.getReport(foreignId)).isInstanceOf(ForbiddenOperationException.class);
        assertThatThrownBy(() -> reports.getVersions(foreignId)).isInstanceOf(ForbiddenOperationException.class);
        assertThatThrownBy(() -> reports.saveDraft(foreignId, FINDINGS))
                .isInstanceOf(ForbiddenOperationException.class);
        assertThatThrownBy(() -> reports.sign(foreignId, 1, 1)).isInstanceOf(ForbiddenOperationException.class);

        long unknownId = 999;
        assertThatThrownBy(() -> reports.getReport(unknownId)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> reports.getVersions(unknownId)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> reports.saveDraft(unknownId, FINDINGS)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> reports.sign(unknownId, 1, 1)).isInstanceOf(NotFoundException.class);

        long withoutReport = 107;
        givenRequest(withoutReport, RequestStatus.PERFORMED, PHYSICIAN);
        assertThatThrownBy(() -> reports.sign(withoutReport, 1, 1)).isInstanceOf(NotFoundException.class);
    }

    private static String reportResource(long requestId) {
        return "patient/" + PATIENT + "/report/" + requestId;
    }

    private ReportDto sign(ReportDto draft) {
        return reports.sign(draft.reportId(), draft.draftId().orElseThrow(), draft.revision());
    }

    private void givenRequest(long id, RequestStatus status, String physicianId) {
        when(requests.findById(id)).thenReturn(Optional.of(new RequestDto(id, PATIENT, "RX-THORAX",
                "Fictitious reason", "Fictitious indication", "ROUTINE", status, physicianId,
                Instant.parse("2026-12-01T08:00:00Z"))));
    }
}
