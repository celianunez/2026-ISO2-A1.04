package es.uclm.sescam.metrics.web;

import es.uclm.sescam.metrics.api.ExportFormat;
import es.uclm.sescam.metrics.api.ExportedFile;
import es.uclm.sescam.metrics.api.GlobalStatisticsDto;
import es.uclm.sescam.metrics.api.IMetricsService;
import es.uclm.sescam.metrics.api.InvalidMetricsFilterException;
import es.uclm.sescam.metrics.api.MetricsPeriod;
import es.uclm.sescam.metrics.api.PhysicianMetricsDto;
import es.uclm.sescam.metrics.domain.PeriodBounds;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;
import es.uclm.sescam.metrics.api.OperationalReportDto;
import es.uclm.sescam.metrics.api.OperationalReportFilter;

/**
 * Endpoints of the metrics engine. CU-11: {@code GET /api/metrics/physician?from=yyyy-MM-dd&to=yyyy-MM-dd}, the
 * metrics of the physician of the session; without dates, the last {@link PeriodBounds#DEFAULT_DAYS} days up to today.
 * CU-22: {@code GET /api/metrics/global?from=yyyy-MM-dd&to=yyyy-MM-dd} and
 * {@code GET /api/metrics/global/export?from=yyyy-MM-dd&to=yyyy-MM-dd&format=CSV}, both for administrators. CU-16 adds
 * its endpoints here, each with its role.
 */
@RestController
@RequestMapping("/api/metrics")
public class MetricsController {

    private final IMetricsService metrics;
    private final Clock clock;

    public MetricsController(IMetricsService metrics, ObjectProvider<Clock> clocks) {
        this.metrics = metrics;
        this.clock = clocks.getIfUnique(() -> Clock.system(PeriodBounds.HOSPITAL_ZONE));
    }

    @GetMapping("/physician")
    @PreAuthorize("hasRole('PHYSICIAN')")
    public PhysicianMetricsDto physician(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return metrics.physicianMetrics(period(from, to));
    }

    @GetMapping("/operational")
    @PreAuthorize("hasRole('ADMISSIONS')")
    public OperationalReportDto operational(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam Optional<String> testTypeCode,
            @RequestParam Optional<String> priority) {
        return metrics.operationalReport(new OperationalReportFilter(period(from, to), testTypeCode, priority));
    }

    @GetMapping("/operational/export")
    @PreAuthorize("hasRole('ADMISSIONS')")
    public ResponseEntity<byte[]> exportOperational(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam Optional<String> testTypeCode,
            @RequestParam Optional<String> priority,
            @RequestParam(defaultValue = "CSV") ExportFormat format) {
        var filter = new OperationalReportFilter(period(from, to), testTypeCode, priority);
        return download(metrics.exportOperationalReport(filter, format));
    }

    @GetMapping("/global")
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public GlobalStatisticsDto global(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return metrics.globalStatistics(period(from, to));
    }

    /**
     * Exports the global statistics as a file (step 4 of CU-22): the browser downloads it with the name of the server,
     * so the link can be a plain {@code href} without JavaScript. The figures are the ones of {@link #global}.
     */
    @GetMapping("/global/export")
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public ResponseEntity<byte[]> exportGlobal(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "CSV") ExportFormat format) {
        ExportedFile file = metrics.exportGlobalStatistics(period(from, to), format);
        return download(file);
    }

    private ResponseEntity<byte[]> download(ExportedFile file) {
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(file.fileName()).build().toString())
                .body(file.content());
    }

    /** The period of the request: without dates, the last {@link PeriodBounds#DEFAULT_DAYS} days up to today. */
    private MetricsPeriod period(LocalDate from, LocalDate to) {
        LocalDate today = LocalDate.now(clock.withZone(PeriodBounds.HOSPITAL_ZONE));
        return PeriodBounds.withDefaults(from, to, today);
    }

    @ExceptionHandler(InvalidMetricsFilterException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> invalid(InvalidMetricsFilterException failure) {
        return Map.of("error", "bad_request", "message", failure.getMessage(), "field", failure.field());
    }
}
