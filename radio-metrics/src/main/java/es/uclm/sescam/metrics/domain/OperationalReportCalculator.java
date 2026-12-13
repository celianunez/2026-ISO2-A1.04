package es.uclm.sescam.metrics.domain;

import es.uclm.sescam.metrics.api.OperationalReportDto;
import es.uclm.sescam.metrics.api.OperationalReportFilter;
import es.uclm.sescam.metrics.api.RoomOccupancyDto;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.NavigableMap;
import java.util.OptionalDouble;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

/** CU-16. Capacity follows the schedule in force on each hospital date, independently of demand. */
public final class OperationalReportCalculator {
    public record Slot(String room, LocalDateTime start, LocalDateTime end, boolean cancelled) {}
    public record Hours(DayOfWeek weekday, LocalTime opening, LocalTime closing) {}
    public record Schedule(String room, LocalDate since, List<Hours> hours) {}

    private OperationalReportCalculator() {}

    public static OperationalReportDto calculate(OperationalReportFilter filter, List<Slot> slots,
                                                  List<Schedule> schedules, List<PerformedTest> tests) {
        var bounds = PeriodBounds.of(filter.period());
        var versions = new TreeMap<String, NavigableMap<LocalDate, List<Hours>>>();
        for (Schedule schedule : schedules) {
            versions.computeIfAbsent(schedule.room(), key -> new TreeMap<>())
                    .put(schedule.since(), schedule.hours());
        }
        var bookings = slots.stream().collect(Collectors.groupingBy(Slot::room));
        var rooms = new TreeSet<>(versions.keySet());
        rooms.addAll(bookings.keySet());
        var occupancy = new ArrayList<RoomOccupancyDto>();
        for (String room : rooms) {
            occupancy.add(occupancy(room, bounds, versions.getOrDefault(room, new TreeMap<>()),
                    bookings.getOrDefault(room, List.of())));
        }
        var waits = tests.stream()
                .filter(t -> filter.priority().map(t.priority()::equals).orElse(true))
                .filter(t -> filter.testTypeCode().map(t.testTypeCode()::equals).orElse(true))
                .mapToLong(t -> Duration.between(t.prescribedAt(),
                        t.performedAt().atZone(PeriodBounds.HOSPITAL_ZONE).toInstant()).toSeconds())
                .summaryStatistics();
        long cancelled = slots.stream().filter(Slot::cancelled).count();
        return new OperationalReportDto(filter, occupancy, ratio(waits.getSum(), waits.getCount() * 86400L),
                slots.size(), cancelled, ratio(100 * cancelled, slots.size()));
    }

    private static RoomOccupancyDto occupancy(String room, PeriodBounds bounds,
                                               NavigableMap<LocalDate, List<Hours>> versions, List<Slot> slots) {
        // One bit per local minute. Union avoids double-counting overlaps, including split shifts.
        var open = new BitSet();
        for (LocalDate day = bounds.from(); !day.isAfter(bounds.to()); day = day.plusDays(1)) {
            var active = versions.floorEntry(day);
            if (active == null) {
                continue;
            }
            for (Hours hours : active.getValue()) {
                if (hours.weekday() == day.getDayOfWeek()) {
                    open.set(minute(bounds, day.atTime(hours.opening())), minute(bounds, day.atTime(hours.closing())));
                }
            }
        }
        var booked = new BitSet();
        for (Slot slot : slots) {
            if (!slot.cancelled()) {
                booked.set(minute(bounds, slot.start()), minute(bounds, slot.end()));
            }
        }
        booked.and(open);
        return new RoomOccupancyDto(room, booked.cardinality(), open.cardinality(),
                ratio(100L * booked.cardinality(), open.cardinality()));
    }

    private static int minute(PeriodBounds bounds, LocalDateTime time) {
        return Math.toIntExact(Duration.between(bounds.start(), time.isAfter(bounds.end()) ? bounds.end() : time)
                .toMinutes());
    }

    private static OptionalDouble ratio(long numerator, long denominator) {
        return denominator == 0 ? OptionalDouble.empty() : OptionalDouble.of(BigDecimal.valueOf(numerator)
                .divide(BigDecimal.valueOf(denominator), 2, RoundingMode.HALF_UP).doubleValue());
    }
}
