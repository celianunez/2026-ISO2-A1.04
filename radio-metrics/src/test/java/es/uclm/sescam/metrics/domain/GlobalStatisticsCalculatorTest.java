package es.uclm.sescam.metrics.domain;

import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.metrics.api.GlobalStatisticsDto;
import es.uclm.sescam.metrics.api.MetricsPeriod;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The aggregations of CU-22 (D-11, D-66): totals are the sums of the breakdown and the order is stable. */
class GlobalStatisticsCalculatorTest {

    private static final MetricsPeriod PERIOD =
            new MetricsPeriod(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 10));

    @Test
    @DisplayName("a test type that only has one kind of activity still appears, ordered by code")
    void aTestTypeWithOneKindOfActivityAppears() {
        Map<String, Long> requests = new HashMap<>(Map.of("RX-THORAX", 2L, "CT-HEAD", 1L));
        Map<String, Long> appointments = new HashMap<>(Map.of("RX-THORAX", 1L));
        Map<String, Long> performed = new HashMap<>(Map.of("US-ABDOMEN", 3L));
        Map<Role, Long> byRole = new EnumMap<>(Role.class);
        byRole.put(Role.PHYSICIAN, 2L);

        GlobalStatisticsDto statistics = GlobalStatisticsCalculator.compute(PERIOD, 2, requests, appointments,
                performed, byRole);

        assertThat(statistics.period()).isEqualTo(PERIOD);
        assertThat(statistics.requests()).isEqualTo(3);
        assertThat(statistics.appointments()).isEqualTo(1);
        assertThat(statistics.performedTests()).isEqualTo(3);
        assertThat(statistics.activeUsers()).isEqualTo(2);
        assertThat(statistics.byTestType()).extracting(type -> type.testTypeCode())
                .containsExactly("CT-HEAD", "RX-THORAX", "US-ABDOMEN");
        assertThat(statistics.byTestType()).extracting(type -> type.requests()).containsExactly(1L, 2L, 0L);
        assertThat(statistics.byTestType()).extracting(type -> type.appointments()).containsExactly(0L, 1L, 0L);
        assertThat(statistics.byTestType()).extracting(type -> type.performedTests()).containsExactly(0L, 0L, 3L);
    }

    @Test
    @DisplayName("the roles are ordered as the Role enum; a role with no activity is left out")
    void theRolesAreOrderedAsTheEnum() {
        Map<Role, Long> byRole = new EnumMap<>(Role.class);
        byRole.put(Role.ADMINISTRATOR, 1L);
        byRole.put(Role.PATIENT, 4L);

        GlobalStatisticsDto statistics = GlobalStatisticsCalculator.compute(PERIOD, 5, Map.of(), Map.of(), Map.of(),
                byRole);

        assertThat(statistics.byRole()).extracting(row -> row.role()).containsExactly(Role.PATIENT, Role.ADMINISTRATOR);
        assertThat(statistics.byRole()).extracting(row -> row.activeUsers()).containsExactly(4L, 1L);
        assertThat(statistics.byTestType()).isEmpty();
    }

    @Test
    @DisplayName("an empty period gives zero counts and empty breakdowns (A1)")
    void anEmptyPeriodGivesZeroCounts() {
        GlobalStatisticsDto statistics = GlobalStatisticsCalculator.compute(PERIOD, 0, Map.of(), Map.of(), Map.of(),
                Map.of());

        assertThat(statistics.activeUsers()).isZero();
        assertThat(statistics.requests()).isZero();
        assertThat(statistics.appointments()).isZero();
        assertThat(statistics.performedTests()).isZero();
        assertThat(statistics.byTestType()).isEmpty();
        assertThat(statistics.byRole()).isEmpty();
    }
}
