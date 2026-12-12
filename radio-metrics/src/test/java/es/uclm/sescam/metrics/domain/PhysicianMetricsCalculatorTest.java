package es.uclm.sescam.metrics.domain;

import es.uclm.sescam.metrics.api.FollowUpComplianceDto;
import es.uclm.sescam.metrics.api.ResourceUseDto;
import es.uclm.sescam.metrics.api.WaitByPriorityDto;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;

import static org.assertj.core.api.Assertions.assertThat;

/** The formulas of HU-11-T1, checked against hand calculations. */
class PhysicianMetricsCalculatorTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 12);
    private static final List<PriorityLevel> LEVELS = List.of(new PriorityLevel("ROUTINE", 3),
            new PriorityLevel("URGENT", 1), new PriorityLevel("PREFERENTIAL", 2));

    private static PerformedTest performed(String priority, String room, String modality, LocalDateTime prescribed,
                                           LocalDateTime performed) {
        return new PerformedTest(1, priority, "TT", modality, room,
                ZonedDateTime.of(prescribed, PeriodBounds.HOSPITAL_ZONE).toInstant(), performed);
    }

    private static FollowUpDate followUp(int plannedDay, Integer performedDay) {
        return new FollowUpDate(LocalDate.of(2026, 12, plannedDay), Optional.ofNullable(performedDay)
                .map(day -> LocalDateTime.of(2026, 12, day, 10, 0)));
    }

    @Test
    @DisplayName("2: average wait by priority, in rank order, a level without tests has no average")
    void waitByPriority() {
        List<WaitByPriorityDto> rows = PhysicianMetricsCalculator.waitByPriority(LEVELS, List.of(
                performed("URGENT", "R", "XRAY", LocalDateTime.of(2026, 12, 1, 9, 0),
                        LocalDateTime.of(2026, 12, 2, 9, 0)),
                performed("URGENT", "R", "XRAY", LocalDateTime.of(2026, 12, 1, 9, 0),
                        LocalDateTime.of(2026, 12, 3, 9, 0)),
                performed("ROUTINE", "R", "XRAY", LocalDateTime.of(2026, 12, 1, 9, 0),
                        LocalDateTime.of(2026, 12, 11, 21, 0))));

        assertThat(rows).containsExactly(
                new WaitByPriorityDto("URGENT", 2, OptionalDouble.of(1.5)),
                new WaitByPriorityDto("PREFERENTIAL", 0, OptionalDouble.empty()),
                new WaitByPriorityDto("ROUTINE", 1, OptionalDouble.of(10.5)));
    }

    @Test
    @DisplayName("the wait counts real hours across the change to summer time")
    void waitAcrossTheChangeOfTime() {
        List<WaitByPriorityDto> rows = PhysicianMetricsCalculator.waitByPriority(List.of(), List.of(
                performed("URGENT", "R", "XRAY", LocalDateTime.of(2026, 3, 28, 12, 0),
                        LocalDateTime.of(2026, 3, 29, 12, 0))));

        // 29/03/2026 has 23 hours in Madrid.
        assertThat(rows.get(0).averageWaitDays()).isEqualTo(OptionalDouble.of(0.96));
    }

    @Test
    @DisplayName("a priority that is no longer configured follows the configured ones, alphabetically")
    void unknownPrioritiesGoLast() {
        List<WaitByPriorityDto> rows = PhysicianMetricsCalculator.waitByPriority(LEVELS, List.of(
                performed("ZETA", "R", "XRAY", LocalDateTime.of(2026, 12, 1, 9, 0),
                        LocalDateTime.of(2026, 12, 2, 9, 0)),
                performed("OLD", "R", "XRAY", LocalDateTime.of(2026, 12, 1, 9, 0),
                        LocalDateTime.of(2026, 12, 2, 9, 0))));

        assertThat(rows).extracting(WaitByPriorityDto::priority)
                .containsExactly("URGENT", "PREFERENTIAL", "ROUTINE", "OLD", "ZETA");
    }

    @Test
    @DisplayName("2: resource use by room and modality, most used first")
    void resourceUse() {
        LocalDateTime day = LocalDateTime.of(2026, 12, 1, 9, 0);
        List<ResourceUseDto> rows = PhysicianMetricsCalculator.resourceUse(List.of(
                performed("URGENT", "CT-1", "CT", day, day),
                performed("URGENT", "RX-1", "XRAY", day, day),
                performed("ROUTINE", "RX-1", "XRAY", day, day),
                performed("ROUTINE", "RX-1", "MAMMO", day, day)));

        assertThat(rows).containsExactly(
                new ResourceUseDto("RX-1", "XRAY", 2),
                new ResourceUseDto("CT-1", "CT", 1),
                new ResourceUseDto("RX-1", "MAMMO", 1));
    }

    @Test
    @DisplayName("8: performed 7 days after the planned date is on time, 8 days is late")
    void theToleranceIsSevenDays() {
        assertThat(PhysicianMetricsCalculator.compliance(List.of(followUp(1, 8)), TODAY))
                .isEqualTo(new FollowUpComplianceDto(1, 1, OptionalDouble.of(100.0)));
        assertThat(PhysicianMetricsCalculator.compliance(List.of(followUp(1, 9)), TODAY))
                .isEqualTo(new FollowUpComplianceDto(1, 0, OptionalDouble.of(0.0)));
    }

    @Test
    @DisplayName("2: a date inside its tolerance counts only once performed; a passed one counts as late")
    void openDatesAreNotDueYet() {
        FollowUpComplianceDto compliance = PhysicianMetricsCalculator.compliance(List.of(
                followUp(1, 3),         // on time
                followUp(2, 9),         // on time, the last day
                followUp(3, 11),        // late
                followUp(4, null),      // not performed, tolerance ended on 11/12: late
                followUp(5, null),      // not performed, tolerance ends today: not counted yet
                followUp(10, 11)),      // on time, inside its tolerance
                TODAY);

        assertThat(compliance).isEqualTo(new FollowUpComplianceDto(5, 3, OptionalDouble.of(60.0)));
    }

    @Test
    @DisplayName("3: without data every indicator is empty (A1)")
    void emptyIndicators() {
        PeriodBounds bounds = PeriodBounds.of(new es.uclm.sescam.metrics.api.MetricsPeriod(TODAY, TODAY));

        var metrics = PhysicianMetricsCalculator.compute(bounds, List.of(), List.of(), List.of(), TODAY);

        assertThat(metrics.waitByPriority()).isEmpty();
        assertThat(metrics.resourceUse()).isEmpty();
        assertThat(metrics.followUps()).isEqualTo(new FollowUpComplianceDto(0, 0, OptionalDouble.empty()));
    }
}
