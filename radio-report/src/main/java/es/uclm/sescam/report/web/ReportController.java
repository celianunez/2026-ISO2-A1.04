package es.uclm.sescam.report.web;

import es.uclm.sescam.common.api.CurrentUser;
import es.uclm.sescam.execution.api.ExecutionDto;
import es.uclm.sescam.execution.api.IExecutionService;
import es.uclm.sescam.report.api.IReportService;
import es.uclm.sescam.report.api.ReportContent;
import es.uclm.sescam.report.api.ReportDto;
import es.uclm.sescam.report.api.ReportRejectedException;
import es.uclm.sescam.request.api.IRequestService;
import es.uclm.sescam.request.api.RequestFilter;
import es.uclm.sescam.request.api.RequestStatus;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

@RestController
@RequestMapping("/api/reports")
@PreAuthorize("hasRole('PHYSICIAN')")
public class ReportController {

    private final IReportService reports;
    private final IRequestService requests;
    private final IExecutionService executions;

    public ReportController(IReportService reports, IRequestService requests, @Lazy IExecutionService executions) {
        this.reports = reports;
        this.requests = requests;
        this.executions = executions;
    }

    @GetMapping("/requests")
    public List<ReportSummary> listRequests() {
        String physician = CurrentUser.requireUserId();
        return Stream.of(RequestStatus.PERFORMED, RequestStatus.REPORTED)
                .flatMap(status -> requests.find(new RequestFilter(null, status, null)).stream())
                .filter(request -> physician.equals(request.physicianId()))
                .map(request -> reports.getReport(request.id())
                        .map(report -> new ReportSummary(request.id(), request.testTypeCode(),
                                report.status().name(), report.version()))
                        .orElseGet(() -> new ReportSummary(request.id(), request.testTypeCode(), "NONE", null)))
                .toList();
    }

    @GetMapping("/by-request/{requestId}")
    public ReportDetails getReport(@PathVariable("requestId") long requestId) {
        Optional<ReportDto> report = reports.getReport(requestId);
        return new ReportDetails(report, executions.getExecution(requestId));
    }

    @GetMapping("/by-request/{requestId}/versions")
    public List<ReportDto> getVersions(@PathVariable("requestId") long requestId) {
        return reports.getVersions(requestId);
    }

    @PutMapping("/by-request/{requestId}/draft")
    public ReportDto saveDraft(@PathVariable("requestId") long requestId, @RequestBody ReportContent content) {
        return reports.saveDraft(requestId, content);
    }

    @PostMapping("/{reportId}/sign")
    public ReportDto sign(@PathVariable("reportId") long reportId, @RequestBody SignInput input) {
        return reports.sign(reportId, input.draftId(), input.expectedRevision());
    }

    @ExceptionHandler(ReportRejectedException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> rejected(ReportRejectedException failure) {
        return Map.of("error", "bad_request", "reason", failure.reason().name(), "message", failure.getMessage());
    }

    public record ReportSummary(long requestId, String testTypeCode, String status, Integer version) {
    }

    public record ReportDetails(Optional<ReportDto> report, Optional<ExecutionDto> execution) {
    }

    public record SignInput(long draftId, long expectedRevision) {
    }
}
