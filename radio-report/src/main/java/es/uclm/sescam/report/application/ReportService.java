package es.uclm.sescam.report.application;

import es.uclm.sescam.audit.api.AuditResult;
import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.common.api.CurrentUser;
import es.uclm.sescam.common.api.ForbiddenOperationException;
import es.uclm.sescam.common.api.NotFoundException;
import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.common.api.UserRef;
import es.uclm.sescam.notification.api.INotificationService;
import es.uclm.sescam.notification.api.NotificationType;
import es.uclm.sescam.report.api.IReportService;
import es.uclm.sescam.report.api.ReportContent;
import es.uclm.sescam.report.api.ReportDto;
import es.uclm.sescam.report.api.ReportRejectedException;
import es.uclm.sescam.report.domain.ReportVersion;
import es.uclm.sescam.report.infrastructure.ReportVersionRepository;
import es.uclm.sescam.request.api.IRequestService;
import es.uclm.sescam.request.api.RequestDto;
import es.uclm.sescam.request.api.RequestStatus;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.IntStream;

import static es.uclm.sescam.report.api.ReportRejectedException.Reason.NO_DRAFT;
import static es.uclm.sescam.report.api.ReportRejectedException.Reason.REQUEST_NOT_PERFORMED;

/** CU-09 report operations. The report ID is the request ID, so saves and signatures share the same lock key. */
@Service
public class ReportService implements IReportService {

    private final ReportVersionRepository versions;
    private final IRequestService requests;
    private final INotificationService notifications;
    private final IAuditService audit;
    private final Clock clock;
    private final List<ReentrantLock> reportLocks = IntStream.range(0, 64).mapToObj(index -> new ReentrantLock()).toList();

    public ReportService(ReportVersionRepository versions, IRequestService requests,
            INotificationService notifications, IAuditService audit, ObjectProvider<Clock> clocks) {
        this.versions = versions;
        this.requests = requests;
        this.notifications = notifications;
        this.audit = audit;
        this.clock = clocks.getIfUnique(Clock::systemUTC);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ReportDto> getReport(long requestId) {
        UserRef actor = physician();
        RequestDto request = ownedRequest(requestId, actor, "READ");
        audit.record(actor, "READ", resource(request));
        return versions.findFirstByRequestIdOrderByNumberDesc(requestId).map(ReportVersion::toDto);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ReportDto> getVersions(long requestId) {
        UserRef actor = physician();
        RequestDto request = ownedRequest(requestId, actor, "READ");
        audit.record(actor, "READ", resource(request));
        return versions.findByRequestIdAndSignedAtIsNotNullOrderByNumberAsc(requestId).stream()
                .map(ReportVersion::toDto).toList();
    }

    @Override
    @Transactional
    public ReportDto saveDraft(long requestId, ReportContent content) {
        UserRef actor = physician();
        lockUntilCompletion(requestId);
        RequestDto request = ownedRequest(requestId, actor, "SAVE_DRAFT");
        requirePerformed(request);
        Optional<ReportVersion> latest = versions.findFirstByRequestIdOrderByNumberDesc(requestId);
        ReportVersion draft = latest.filter(version -> !version.signed()).orElseGet(
                () -> new ReportVersion(requestId, latest.map(version -> version.number() + 1).orElse(1)));
        draft.save(content, clock.instant());
        versions.save(draft);
        audit.recordInCurrentTransaction(actor, "SAVE_DRAFT", resource(request));
        return draft.toDto();
    }

    @Override
    @Transactional
    public ReportDto sign(long reportId, long draftId, long expectedRevision) {
        UserRef actor = physician();
        lockUntilCompletion(reportId);
        RequestDto request = ownedRequest(reportId, actor, "SIGN");
        requirePerformed(request);
        ReportVersion draft = versions.findFirstByRequestIdOrderByNumberDesc(reportId)
                .orElseThrow(() -> new NotFoundException("Report " + reportId + " was not found"));
        if (draft.signed()) throw new ReportRejectedException(NO_DRAFT, "The report has no unsigned draft");
        draft.sign(draftId, expectedRevision, actor.id(), clock.instant());
        if (request.status() == RequestStatus.PERFORMED) requests.markReported(request.id());
        notifications.notify(request.patientId(), NotificationType.REPORT_AVAILABLE,
                "A signed diagnostic report is available for your request.");
        audit.recordInCurrentTransaction(actor, "SIGN", resource(request));
        return draft.toDto();
    }

    private RequestDto ownedRequest(long requestId, UserRef actor, String action) {
        RequestDto request = requests.findById(requestId)
                .orElseThrow(() -> new NotFoundException("Request " + requestId + " was not found"));
        if (!actor.id().equals(request.physicianId())) {
            audit.record(actor, action, resource(request), AuditResult.FAILURE);
            throw new ForbiddenOperationException("The request belongs to another physician");
        }
        return request;
    }

    private static UserRef physician() {
        if (!CurrentUser.hasRole(Role.PHYSICIAN)) {
            throw new ForbiddenOperationException("The physician role is required");
        }
        String id = CurrentUser.requireUserId();
        return new UserRef(id, id, Role.PHYSICIAN);
    }

    private static void requirePerformed(RequestDto request) {
        if (request.status() != RequestStatus.PERFORMED && request.status() != RequestStatus.REPORTED) {
            throw new ReportRejectedException(REQUEST_NOT_PERFORMED, "The request has not been performed");
        }
    }

    private static String resource(RequestDto request) {
        String suffix = "report/" + request.id();
        String full = "patient/" + request.patientId() + "/" + suffix;
        return full.length() <= IAuditService.MAX_RESOURCE_LENGTH ? full : suffix;
    }

    /** Serializes creation and updates of the same report until commit in the single application process. */
    private void lockUntilCompletion(long reportId) {
        ReentrantLock lock = reportLocks.get(Math.floorMod(Long.hashCode(reportId), reportLocks.size()));
        lock.lock();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                lock.unlock();
            }
        });
    }
}
