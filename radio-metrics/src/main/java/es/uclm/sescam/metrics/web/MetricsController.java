package es.uclm.sescam.metrics.web;

import es.uclm.sescam.metrics.api.IMetricsService;
import es.uclm.sescam.metrics.api.InvalidMetricsFilterException;
import es.uclm.sescam.metrics.api.PhysicianMetricsDto;
import es.uclm.sescam.metrics.domain.PeriodBounds;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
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

/**
 * Endpoints of the metrics engine. CU-11: {@code GET /api/metrics/physician?from=yyyy-MM-dd&to=yyyy-MM-dd}, the
 * metrics of the physician of the session; without dates, the last {@link PeriodBounds#DEFAULT_DAYS} days up to today.
 * CU-16 and CU-22 add their endpoints here, each with its role.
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
        LocalDate today = LocalDate.now(clock.withZone(PeriodBounds.HOSPITAL_ZONE));
        return metrics.physicianMetrics(PeriodBounds.withDefaults(from, to, today));
    }

    @ExceptionHandler(InvalidMetricsFilterException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> invalid(InvalidMetricsFilterException failure) {
        return Map.of("error", "bad_request", "message", failure.getMessage(), "field", failure.field());
    }
}
