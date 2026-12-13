package es.uclm.sescam.metrics.domain;

import es.uclm.sescam.metrics.api.IMetricsService;
import es.uclm.sescam.metrics.api.InvalidMetricsFilterException;
import es.uclm.sescam.metrics.api.MetricsPeriod;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

/**
 * A checked period of the metrics (D-63): both days included, in the time zone of the hospital. Executions and
 * appointments are stored in the local time of the hospital, so the period is the interval
 * [{@link #start()}, {@link #end()}) of local date-times.
 *
 * @param from first day of the period
 * @param to   last day of the period
 */
public record PeriodBounds(LocalDate from, LocalDate to) {

    /** Time zone of the hospital: the days of a period are days of this zone. */
    public static final ZoneId HOSPITAL_ZONE = ZoneId.of("Europe/Madrid");

    /** Days of the period chosen when the client gives no dates (step 1 of CU-11). */
    public static final int DEFAULT_DAYS = 30;

    /**
     * Checks a period of the contract (E1 of CU-11, CU-16 and CU-22).
     *
     * @param period the period asked for
     * @return the checked period
     * @throws InvalidMetricsFilterException on the field {@code from} if the start is missing, or on the field
     *                                       {@code to} if the end is missing, before the start or more than
     *                                       {@link IMetricsService#MAX_PERIOD_DAYS} days after it
     */
    public static PeriodBounds of(MetricsPeriod period) {
        if (period == null || period.from() == null) {
            throw new InvalidMetricsFilterException("from", "The start of the period is required");
        }
        if (period.to() == null) {
            throw new InvalidMetricsFilterException("to", "The end of the period is required");
        }
        if (period.to().isBefore(period.from())) {
            throw new InvalidMetricsFilterException("to", "The end of the period is before its start");
        }
        if (ChronoUnit.DAYS.between(period.from(), period.to()) + 1 > IMetricsService.MAX_PERIOD_DAYS) {
            throw new InvalidMetricsFilterException("to",
                    "The period is longer than " + IMetricsService.MAX_PERIOD_DAYS + " days");
        }
        return new PeriodBounds(period.from(), period.to());
    }

    /**
     * Completes the dates the client did not give: the end is today and the start is {@link #DEFAULT_DAYS} days
     * before the end, both included.
     *
     * @param from  the start, or {@code null}
     * @param to    the end, or {@code null}
     * @param today today in the hospital
     * @return the period, not yet checked
     */
    public static MetricsPeriod withDefaults(LocalDate from, LocalDate to, LocalDate today) {
        LocalDate end = to == null ? today : to;
        LocalDate start = from == null ? end.minusDays(DEFAULT_DAYS - 1L) : from;
        return new MetricsPeriod(start, end);
    }

    /** @return the first instant of the period, local time of the hospital (included) */
    public LocalDateTime start() {
        return from.atStartOfDay();
    }

    /** @return the first instant after the period, local time of the hospital (excluded) */
    public LocalDateTime end() {
        return to.plusDays(1).atStartOfDay();
    }

    /** @return the period as it is given back to the client */
    public MetricsPeriod period() {
        return new MetricsPeriod(from, to);
    }
}
