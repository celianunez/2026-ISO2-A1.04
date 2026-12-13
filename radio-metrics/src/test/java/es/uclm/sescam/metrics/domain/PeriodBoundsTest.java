package es.uclm.sescam.metrics.domain;

import es.uclm.sescam.metrics.api.InvalidMetricsFilterException;
import es.uclm.sescam.metrics.api.MetricsPeriod;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** E1 of CU-11 and the default period of step 1 (D-63). */
class PeriodBoundsTest {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 12);

    @Test
    @DisplayName("a period covers its first and last day: [00:00 of the first, 00:00 after the last)")
    void bothDaysAreIncluded() {
        PeriodBounds bounds = PeriodBounds.of(new MetricsPeriod(DAY, DAY));

        assertThat(bounds.start()).isEqualTo(LocalDateTime.of(2026, 12, 12, 0, 0));
        assertThat(bounds.end()).isEqualTo(LocalDateTime.of(2026, 12, 13, 0, 0));
    }

    @Test
    @DisplayName("366 days are accepted and 367 are rejected on the field to")
    void theLongestPeriodIs366Days() {
        assertThat(PeriodBounds.of(new MetricsPeriod(DAY.minusDays(365), DAY)).from()).isEqualTo(DAY.minusDays(365));

        assertThatThrownBy(() -> PeriodBounds.of(new MetricsPeriod(DAY.minusDays(366), DAY)))
                .isInstanceOfSatisfying(InvalidMetricsFilterException.class,
                        error -> assertThat(error.field()).isEqualTo("to"));
    }

    @Test
    @DisplayName("an end before the start is rejected on the field to")
    void theEndCannotBeBeforeTheStart() {
        assertThatThrownBy(() -> PeriodBounds.of(new MetricsPeriod(DAY, DAY.minusDays(1))))
                .isInstanceOfSatisfying(InvalidMetricsFilterException.class,
                        error -> assertThat(error.field()).isEqualTo("to"));
    }

    @Test
    @DisplayName("a missing start or end is rejected on its field")
    void bothDaysAreRequired() {
        assertThatThrownBy(() -> PeriodBounds.of(null))
                .isInstanceOfSatisfying(InvalidMetricsFilterException.class,
                        error -> assertThat(error.field()).isEqualTo("from"));
        assertThatThrownBy(() -> PeriodBounds.of(new MetricsPeriod(DAY, null)))
                .isInstanceOfSatisfying(InvalidMetricsFilterException.class,
                        error -> assertThat(error.field()).isEqualTo("to"));
    }

    @Test
    @DisplayName("without dates the period is the last 30 days up to today; a given date is kept")
    void defaults() {
        assertThat(PeriodBounds.withDefaults(null, null, DAY))
                .isEqualTo(new MetricsPeriod(LocalDate.of(2026, 11, 13), DAY));
        assertThat(PeriodBounds.withDefaults(null, LocalDate.of(2026, 1, 30), DAY))
                .isEqualTo(new MetricsPeriod(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 30)));
        assertThat(PeriodBounds.withDefaults(LocalDate.of(2026, 12, 1), null, DAY))
                .isEqualTo(new MetricsPeriod(LocalDate.of(2026, 12, 1), DAY));
    }
}
