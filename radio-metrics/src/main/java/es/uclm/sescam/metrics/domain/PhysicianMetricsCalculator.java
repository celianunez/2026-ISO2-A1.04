package es.uclm.sescam.metrics.domain;

import es.uclm.sescam.metrics.api.FollowUpComplianceDto;
import es.uclm.sescam.metrics.api.PhysicianMetricsDto;
import es.uclm.sescam.metrics.api.ResourceUseDto;
import es.uclm.sescam.metrics.api.WaitByPriorityDto;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.TreeSet;

/**
 * The formulas of CU-11 (HU-11-T1), written in the specification of #256. The caller passes only the rows of the
 * physician of the session (D-47); this class only computes.
 *
 * <ul>
 *   <li><b>Wait by priority:</b> for each request performed in the period, the time from its prescription to the
 *       actual start of its first execution, in days with decimals. One row per configured level, by rank, even with
 *       no test; the codes that are no longer configured follow, alphabetically.</li>
 *   <li><b>Resource use:</b> the same requests, counted by the room or equipment of the execution and the modality of
 *       the test type; most used first.</li>
 *   <li><b>Follow-up compliance:</b> the planned dates of the period, whether their request has been created or
 *       not (an active series whose date the timer has not generated yet, D-60); the dates a suspended series never
 *       generated are not planned any more. A date is <i>on time</i> if its request was performed no later than
 *       {@link #ON_TIME_TOLERANCE_DAYS} days after it (the timer of CU-07 creates the request on the planned date,
 *       so it can never be performed before). A date is <i>due</i> if it is on time or its tolerance has already
 *       passed, so a date without a request counts as late once its tolerance is over; a date still inside its
 *       tolerance and not performed is not counted yet.</li>
 * </ul>
 *
 * <p>Averages and percentages are rounded to two decimals, half up.
 */
public final class PhysicianMetricsCalculator {

    /** Days after the planned date in which a follow-up test still counts as performed on time. */
    public static final int ON_TIME_TOLERANCE_DAYS = 7;

    private static final double SECONDS_PER_DAY = 86_400d;

    private PhysicianMetricsCalculator() {
    }

    /**
     * Computes the three indicators.
     *
     * @param bounds    the period
     * @param levels    the configured priority levels
     * @param performed the requests of the physician performed in the period
     * @param followUps the planned dates of the series of the physician that fall in the period, generated or not
     * @param today     today in the hospital
     * @return the metrics; empty figures when there is no data (A1)
     */
    public static PhysicianMetricsDto compute(PeriodBounds bounds, List<PriorityLevel> levels,
                                              List<PerformedTest> performed, List<FollowUpDate> followUps,
                                              LocalDate today) {
        return new PhysicianMetricsDto(bounds.period(), waitByPriority(levels, performed), resourceUse(performed),
                compliance(followUps, today));
    }

    static List<WaitByPriorityDto> waitByPriority(List<PriorityLevel> levels, List<PerformedTest> performed) {
        Map<String, List<Double>> waits = new LinkedHashMap<>();
        levels.stream().sorted(Comparator.comparingInt(PriorityLevel::rank))
                .forEach(level -> waits.put(level.code(), new ArrayList<>()));
        new TreeSet<>(performed.stream().map(PerformedTest::priority).toList())
                .forEach(code -> waits.putIfAbsent(code, new ArrayList<>()));
        for (PerformedTest test : performed) {
            Duration wait = Duration.between(test.prescribedAt(),
                    test.performedAt().atZone(PeriodBounds.HOSPITAL_ZONE).toInstant());
            waits.get(test.priority()).add(wait.toSeconds() / SECONDS_PER_DAY);
        }
        List<WaitByPriorityDto> rows = new ArrayList<>();
        waits.forEach((code, days) -> rows.add(new WaitByPriorityDto(code, days.size(),
                round(days.stream().mapToDouble(Double::doubleValue).average()))));
        return rows;
    }

    static List<ResourceUseDto> resourceUse(List<PerformedTest> performed) {
        Map<List<String>, Long> counts = new LinkedHashMap<>();
        performed.forEach(test -> counts.merge(List.of(test.room(), test.modality()), 1L, Long::sum));
        return counts.entrySet().stream()
                .map(entry -> new ResourceUseDto(entry.getKey().get(0), entry.getKey().get(1), entry.getValue()))
                .sorted(Comparator.comparingLong(ResourceUseDto::performedTests).reversed()
                        .thenComparing(ResourceUseDto::roomCode).thenComparing(ResourceUseDto::modality))
                .toList();
    }

    static FollowUpComplianceDto compliance(List<FollowUpDate> followUps, LocalDate today) {
        long due = 0;
        long onTime = 0;
        for (FollowUpDate date : followUps) {
            LocalDate lastOnTimeDay = date.plannedDate().plusDays(ON_TIME_TOLERANCE_DAYS);
            boolean performedOnTime = date.performedAt()
                    .filter(performed -> !performed.toLocalDate().isAfter(lastOnTimeDay)).isPresent();
            if (performedOnTime) {
                onTime++;
                due++;
            } else if (lastOnTimeDay.isBefore(today)) {
                due++;
            }
        }
        OptionalDouble percentage = due == 0 ? OptionalDouble.empty() : round(OptionalDouble.of(100d * onTime / due));
        return new FollowUpComplianceDto(due, onTime, percentage);
    }

    private static OptionalDouble round(OptionalDouble value) {
        if (value.isEmpty()) {
            return value;
        }
        return OptionalDouble.of(BigDecimal.valueOf(value.getAsDouble()).setScale(2, RoundingMode.HALF_UP)
                .doubleValue());
    }
}
