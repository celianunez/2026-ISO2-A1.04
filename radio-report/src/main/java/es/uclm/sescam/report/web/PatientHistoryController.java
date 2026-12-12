package es.uclm.sescam.report.web;

import es.uclm.sescam.report.api.HistoryFilter;
import es.uclm.sescam.report.api.IReportService;
import es.uclm.sescam.report.api.InvalidHistoryFilterException;
import es.uclm.sescam.report.api.PatientTestDto;
import es.uclm.sescam.report.api.ReportDto;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/reports/patient/history")
@PreAuthorize("hasRole('PATIENT')")
public class PatientHistoryController {

    private final IReportService reports;

    public PatientHistoryController(IReportService reports) {
        this.reports = reports;
    }

    @GetMapping
    public List<PatientTestDto> history(
            @RequestParam(name = "from", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(name = "to", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(name = "testTypeCode", required = false) String testTypeCode) {
        return reports.getPatientHistory(new HistoryFilter(from, to, testTypeCode));
    }

    @GetMapping("/{requestId}")
    public ResponseEntity<SignedReport> report(@PathVariable("requestId") long requestId) {
        return reports.getPatientReport(requestId).map(SignedReport::from).map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @ExceptionHandler(InvalidHistoryFilterException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> invalidFilter(InvalidHistoryFilterException failure) {
        return Map.of("error", "bad_request", "field", failure.field(), "message", failure.getMessage());
    }

    public record SignedReport(long requestId, int version, String findings, String conclusion, String signerId,
                               Instant signedAt) {

        private static SignedReport from(ReportDto report) {
            return new SignedReport(report.requestId(), report.version(), report.findings(), report.conclusion(),
                    report.signerId().orElseThrow(), report.signedAt().orElseThrow());
        }
    }
}
