package es.uclm.sescam.report.application;

import es.uclm.sescam.audit.api.AuditResult;
import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.common.api.CurrentUser;
import es.uclm.sescam.common.api.ForbiddenOperationException;
import es.uclm.sescam.common.api.NotFoundException;
import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.common.api.UserRef;
import es.uclm.sescam.execution.api.IExecutionService;
import es.uclm.sescam.notification.api.INotificationService;
import es.uclm.sescam.notification.api.NotificationType;
import es.uclm.sescam.report.api.HistoryFilter;
import es.uclm.sescam.report.api.IReportService;
import es.uclm.sescam.report.api.InvalidHistoryFilterException;
import es.uclm.sescam.report.api.PatientTestDto;
import es.uclm.sescam.report.api.ReportAvailability;
import es.uclm.sescam.report.api.ReportContent;
import es.uclm.sescam.report.api.ReportDto;
import es.uclm.sescam.report.api.ReportRejectedException;
import es.uclm.sescam.report.domain.ReportVersion;
import es.uclm.sescam.report.infrastructure.ReportVersionRepository;
import es.uclm.sescam.request.api.IRequestService;
import es.uclm.sescam.request.api.RequestDto;
import es.uclm.sescam.request.api.RequestOwnershipDto;
import es.uclm.sescam.request.api.RequestStatus;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.IntStream;

import static es.uclm.sescam.report.api.ReportRejectedException.Reason.NO_DRAFT;
import static es.uclm.sescam.report.api.ReportRejectedException.Reason.REQUEST_NOT_PERFORMED;

/** Diagnostic reports and patient test history. The report ID is the request ID. */
@Service
public class ReportService implements IReportService {

    private final ReportVersionRepository versions;
    private final IRequestService requests;
    private final IExecutionService executions;
    private final INotificationService notifications;
    private final IAuditService audit;
    private final Clock clock;
    private final List<ReentrantLock> reportLocks = IntStream.range(0, 64).mapToObj(index -> new ReentrantLock()).toList();

    public ReportService(ReportVersionRepository versions, IRequestService requests, IExecutionService executions,
            INotificationService notifications, IAuditService audit, ObjectProvider<Clock> clocks) {
        this.versions = versions;
        this.requests = requests;
        this.executions = executions;
        this.notifications = notifications;
        this.audit = audit;
        this.clock = clocks.getIfUnique(Clock::systemUTC);
    }

    @Override
    @Transactional(readOnly = true)
    public List<PatientTestDto> getPatientHistory(HistoryFilter filter) {
        UserRef actor = patient();
        HistoryFilter criteria = filter == null ? HistoryFilter.all() : filter;
        LocalDate from = criteria.from();
        LocalDate to = criteria.to();
        String testType = criteria.testTypeCode() == null ? "" : criteria.testTypeCode().strip();
        if (from != null && to != null && to.isBefore(from)) {
            throw new InvalidHistoryFilterException("to", "The end date must be on or after the start date");
        }
        List<PatientTestDto> tests = new ArrayList<>();
        for (RequestDto request : requests.findMyRequestsAsPatient()) {
            if (!actor.id().equals(request.patientId()) || !isPerformed(request.status())
                    || (!testType.isEmpty() && !testType.equals(request.testTypeCode()))) continue;
            LocalDate performedOn = executions.getPerformedOnForPatient(request.id()).orElse(null);
            if (performedOn == null || (from != null && performedOn.isBefore(from))
                    || (to != null && performedOn.isAfter(to))) continue;
            ReportAvailability availability = versions.existsByRequestIdAndSignedAtIsNotNull(request.id())
                    ? ReportAvailability.AVAILABLE : ReportAvailability.PENDING;
            tests.add(new PatientTestDto(request.id(), request.testTypeCode(), performedOn, availability));
        }
        audit.record(actor, "READ", patientResource(actor.id(), "report/history"));
        return tests.stream().sorted(Comparator.comparing(PatientTestDto::performedOn)
                .thenComparingLong(PatientTestDto::requestId).reversed()).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ReportDto> getPatientReport(long requestId) {
        UserRef actor = patient();
        RequestOwnershipDto request = requests.findOwnership(requestId).orElseThrow(() -> {
            audit.record(actor, "READ", patientResource(actor.id(), "report/" + requestId), AuditResult.FAILURE);
            return new NotFoundException("Request " + requestId + " was not found");
        });
        String resource = resource(request);
        if (!actor.id().equals(request.patientId())) {
            audit.record(actor, "READ", resource, AuditResult.FAILURE);
            throw new ForbiddenOperationException("The request belongs to another patient");
        }
        if (!isPerformed(request.status()) || executions.getPerformedOnForPatient(requestId).isEmpty()) {
            audit.record(actor, "READ", resource, AuditResult.FAILURE);
            throw new NotFoundException("The request has not been performed");
        }
        Optional<ReportDto> report = versions.findFirstByRequestIdAndSignedAtIsNotNullOrderByNumberDesc(requestId)
                .map(ReportVersion::toDto);
        audit.record(actor, "READ", resource);
        return report;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ReportDto> getReport(long requestId) {
        UserRef actor = physician();
        RequestOwnershipDto request = ownedRequest(requestId, actor, "READ");
        audit.record(actor, "READ", resource(request));
        return versions.findFirstByRequestIdOrderByNumberDesc(requestId).map(ReportVersion::toDto);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ReportDto> getVersions(long requestId) {
        UserRef actor = physician();
        RequestOwnershipDto request = ownedRequest(requestId, actor, "READ");
        audit.record(actor, "READ", resource(request));
        return versions.findByRequestIdAndSignedAtIsNotNullOrderByNumberAsc(requestId).stream()
                .map(ReportVersion::toDto).toList();
    }

    @Override
    @Transactional
    public ReportDto saveDraft(long requestId, ReportContent content) {
        UserRef actor = physician();
        lockUntilCompletion(requestId);
        RequestOwnershipDto request = ownedRequest(requestId, actor, "SAVE_DRAFT");
        requirePerformed(request.status());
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
        RequestOwnershipDto request = ownedRequest(reportId, actor, "SIGN");
        requirePerformed(request.status());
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

    private RequestOwnershipDto ownedRequest(long requestId, UserRef actor, String action) {
        RequestOwnershipDto request = requests.findOwnership(requestId)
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

    private static void requirePerformed(RequestStatus status) {
        if (!isPerformed(status)) {
            throw new ReportRejectedException(REQUEST_NOT_PERFORMED, "The request has not been performed");
        }
    }

    private static boolean isPerformed(RequestStatus status) {
        return status == RequestStatus.PERFORMED || status == RequestStatus.REPORTED;
    }

    private static UserRef patient() {
        if (!CurrentUser.hasRole(Role.PATIENT)) {
            throw new ForbiddenOperationException("The patient role is required");
        }
        String id = CurrentUser.requireUserId();
        return new UserRef(id, id, Role.PATIENT);
    }

    private static String resource(RequestOwnershipDto request) {
        return patientResource(request.patientId(), "report/" + request.id());
    }

    private static String patientResource(String patientId, String suffix) {
        String full = "patient/" + patientId + "/" + suffix;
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
