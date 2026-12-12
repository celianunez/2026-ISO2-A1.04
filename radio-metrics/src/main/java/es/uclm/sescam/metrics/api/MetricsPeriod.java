package es.uclm.sescam.metrics.api;

import java.time.LocalDate;

/**
 * A period of the metrics, both days included, in the time zone of the hospital (D-63). The service rejects a period
 * whose end is before its start or that is longer than {@link IMetricsService#MAX_PERIOD_DAYS} days.
 *
 * @param from first day of the period
 * @param to   last day of the period
 */
public record MetricsPeriod(LocalDate from, LocalDate to) {
}
