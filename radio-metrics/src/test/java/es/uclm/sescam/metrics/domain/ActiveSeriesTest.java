package es.uclm.sescam.metrics.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.Period;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/** The dates of an active series that have no request yet (D-60), with the rule of {@code FollowUpSeries}. */
class ActiveSeriesTest {

    private static final LocalDate FROM = LocalDate.of(2026, 11, 1);
    private static final LocalDate TO = LocalDate.of(2026, 12, 31);

    @Test
    @DisplayName("with repetitions, the dates after the generated ones and inside the period")
    void datesWithRepetitions() {
        ActiveSeries series = new ActiveSeries(LocalDate.of(2026, 10, 26), 0, Period.ofWeeks(1), 2,
                Optional.of(4), Optional.empty());

        // 26/10 and 02/11 are generated; 09/11 and 16/11 are not; there is no fifth date.
        assertThat(series.datesNotGenerated(FROM, TO))
                .containsExactly(LocalDate.of(2026, 11, 9), LocalDate.of(2026, 11, 16));
    }

    @Test
    @DisplayName("with an end date, the last date is the end date itself")
    void datesWithAnEndDate() {
        ActiveSeries series = new ActiveSeries(LocalDate.of(2026, 11, 1), 0, Period.ofMonths(1), 0,
                Optional.empty(), Optional.of(LocalDate.of(2027, 1, 1)));

        assertThat(series.datesNotGenerated(FROM, TO))
                .containsExactly(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 1));
        assertThat(series.datesNotGenerated(FROM, LocalDate.of(2027, 3, 1)))
                .containsExactly(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 1));
    }

    @Test
    @DisplayName("after a change of recurrence the dates follow the anchor and the new interval (A2 of CU-07)")
    void datesFromAMovedAnchor() {
        // Three dates generated, the last one on 15/11 (position 2); then every two weeks.
        ActiveSeries series = new ActiveSeries(LocalDate.of(2026, 11, 15), 2, Period.ofWeeks(2), 3,
                Optional.of(5), Optional.empty());

        assertThat(series.datesNotGenerated(FROM, TO))
                .containsExactly(LocalDate.of(2026, 11, 29), LocalDate.of(2026, 12, 13));
    }

    @Test
    @DisplayName("only the dates inside the period, and never more than 52 dates")
    void datesInsideThePeriodAndTheMaximum() {
        ActiveSeries series = new ActiveSeries(LocalDate.of(2026, 1, 5), 0, Period.ofWeeks(1), 0,
                Optional.empty(), Optional.of(LocalDate.of(2030, 1, 1)));

        assertThat(series.datesNotGenerated(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31)))
                .containsExactly(LocalDate.of(2026, 12, 7), LocalDate.of(2026, 12, 14), LocalDate.of(2026, 12, 21),
                        LocalDate.of(2026, 12, 28));
        assertThat(series.datesNotGenerated(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 12, 31))).isEmpty();
    }

    @Test
    @DisplayName("every date generated, or a series without repetitions nor end date, gives no date")
    void noDatesLeft() {
        assertThat(new ActiveSeries(FROM, 0, Period.ofWeeks(1), 3, Optional.of(3), Optional.empty())
                .datesNotGenerated(FROM, TO)).isEmpty();
        assertThat(new ActiveSeries(FROM, 0, Period.ofWeeks(1), 0, Optional.empty(), Optional.empty())
                .datesNotGenerated(FROM, TO)).isEmpty();
    }
}
