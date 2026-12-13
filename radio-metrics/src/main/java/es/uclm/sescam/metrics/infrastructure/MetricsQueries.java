package es.uclm.sescam.metrics.infrastructure;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.metrics.domain.ActiveSeries;
import es.uclm.sescam.metrics.api.OperationalReportFilter;
import es.uclm.sescam.metrics.domain.OperationalReportCalculator.Hours;
import es.uclm.sescam.metrics.domain.OperationalReportCalculator.Schedule;
import es.uclm.sescam.metrics.domain.OperationalReportCalculator.Slot;
import es.uclm.sescam.metrics.domain.FollowUpDate;
import es.uclm.sescam.metrics.domain.PerformedTest;
import es.uclm.sescam.metrics.domain.PeriodBounds;
import es.uclm.sescam.metrics.domain.PriorityLevel;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.Period;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The read-only queries of the metrics engine (D-63, the exception of D-06): plain {@code SELECT}s on the tables of
 * {@code radio-request}, {@code radio-scheduling}, {@code radio-execution}, {@code radio-catalogue},
 * {@code radio-configuration} and {@code radio-audit}. Nothing is ever written here. The column names are the ones
 * Hibernate gives to the entities of those modules; the integration tests {@code MetricsIT} and
 * {@code GlobalStatisticsIT} of {@code radio-app} run these queries on the real schema.
 *
 * <p>Shared by CU-11, CU-16 and CU-22 (D-11): add the new queries here.
 */
@Repository
public class MetricsQueries {

    /** Modality given to a test whose test type is not in the catalogue. */
    public static final String UNKNOWN_MODALITY = "UNKNOWN";

    /**
     * The requests performed in the period with their first execution. A request whose first execution falls before
     * the period is not counted again because of a later one.
     */
    private static final String PERFORMED = """
            SELECT r.id, r.priority, r.test_type_code, t.modality, e.room_or_equipment, r.created_at, e.actual_start
              FROM diagnostic_requests r
              JOIN executions e ON e.request_id = r.id
              LEFT JOIN test_type t ON t.code = r.test_type_code
             WHERE e.actual_start >= :start AND e.actual_start < :end
               AND NOT EXISTS (SELECT 1 FROM executions f
                                WHERE f.request_id = e.request_id
                                  AND (f.actual_start < e.actual_start
                                       OR (f.actual_start = e.actual_start AND f.id < e.id)))
            """;

    /** The planned dates whose request has been created (one occurrence each), with their first execution. */
    private static final String FOLLOW_UP_DATES = """
            SELECT o.planned_date,
                   (SELECT MIN(e.actual_start) FROM executions e WHERE e.request_id = o.request_id) AS performed_at
              FROM follow_up_occurrences o
              JOIN follow_up_series s ON s.id = o.series_id
             WHERE s.physician_id = :physician AND o.planned_date >= :from AND o.planned_date <= :to
            """;

    /**
     * The active series of a physician, with their recurrence: their dates still without a request are computed from it
     * ({@link ActiveSeries}). A suspended series has no more planned dates (A1 of CU-07), and a finished one has every
     * date generated.
     */
    private static final String ACTIVE_SERIES = """
            SELECT anchor_date, anchor_index, recurrence, generated_count, repetitions, end_date
              FROM follow_up_series
             WHERE physician_id = :physician AND status = 'ACTIVE'
            """;

    private static final String PRIORITY_LEVELS = """
            SELECT parameter_value FROM system_parameter
             WHERE parameter_group = 'PRIORITY_LEVELS' AND parameter_key = 'global' AND valid_from <= :today
             ORDER BY valid_from DESC, id DESC
             FETCH FIRST 1 ROWS ONLY
            """;

    /** Requests prescribed in the period, by test type (CU-22). */
    private static final String REQUESTS_BY_TEST_TYPE = """
            SELECT test_type_code, COUNT(*) AS total
              FROM diagnostic_requests
             WHERE created_at >= :start AND created_at < :end
             GROUP BY test_type_code
            """;

    /** Appointments booked in the period, by test type (CU-22). */
    private static final String APPOINTMENTS_BY_TEST_TYPE = """
            SELECT test_type_code, COUNT(*) AS total
              FROM appointments
             WHERE booked_at >= :start AND booked_at < :end
             GROUP BY test_type_code
            """;

    /**
     * Tests performed in the period, by test type (CU-22). Same rule as {@link #PERFORMED}: only the first execution of
     * a request counts, so a request performed twice is not counted twice.
     */
    private static final String PERFORMED_BY_TEST_TYPE = """
            SELECT r.test_type_code, COUNT(*) AS total
              FROM diagnostic_requests r
              JOIN executions e ON e.request_id = r.id
             WHERE e.actual_start >= :start AND e.actual_start < :end
               AND NOT EXISTS (SELECT 1 FROM executions f
                                WHERE f.request_id = e.request_id
                                  AND (f.actual_start < e.actual_start
                                       OR (f.actual_start = e.actual_start AND f.id < e.id)))
             GROUP BY r.test_type_code
            """;

    /**
     * Active users of the period (CU-22, D-66): distinct user ids with at least one audit entry recorded with a role,
     * successful or failed. The {@code anonymous} entries and the {@code system} timer have no role, and are excluded
     * explicitly too.
     */
    private static final String ACTIVE_USERS = """
            SELECT COUNT(DISTINCT user_id) AS total
              FROM audit_entry
             WHERE occurred_at >= :start AND occurred_at < :end
               AND user_role IS NOT NULL
               AND user_id <> 'anonymous'
               AND user_id <> 'system'
            """;

    /** Active users of the period by role (CU-22, D-66). A user with two roles counts once in each row. */
    private static final String ACTIVE_USERS_BY_ROLE = """
            SELECT user_role, COUNT(DISTINCT user_id) AS total
              FROM audit_entry
             WHERE occurred_at >= :start AND occurred_at < :end
               AND user_role IS NOT NULL
               AND user_id <> 'anonymous'
               AND user_id <> 'system'
             GROUP BY user_role
            """;

    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public MetricsQueries(NamedParameterJdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    /**
     * Returns the requests whose first execution started in the period.
     *
     * @param bounds      the period
     * @param physicianId only the requests prescribed by this physician (CU-11, D-47); empty for every physician
     * @return the performed requests, in no particular order
     */
    public List<PerformedTest> performedTests(PeriodBounds bounds, Optional<String> physicianId) {
        MapSqlParameterSource parameters = new MapSqlParameterSource()
                .addValue("start", bounds.start())
                .addValue("end", bounds.end());
        String sql = PERFORMED;
        if (physicianId.isPresent()) {
            sql += " AND r.physician_id = :physician";
            parameters.addValue("physician", physicianId.get());
        }
        return jdbc.query(sql, parameters, (row, number) -> new PerformedTest(
                row.getLong("id"),
                row.getString("priority"),
                row.getString("test_type_code"),
                Optional.ofNullable(row.getString("modality")).orElse(UNKNOWN_MODALITY),
                row.getString("room_or_equipment"),
                instant(row, "created_at"),
                row.getObject("actual_start", LocalDateTime.class)));
    }

    /**
     * Returns the planned dates of the follow-up series of a physician that fall in the period: the ones whose request
     * has been created, with the actual start of its first execution, and the dates of the active series whose request
     * has not been created yet (D-60), which have no execution. The dates of a suspended series that were never
     * generated are not planned any more, so they are not returned.
     *
     * @param bounds      the period
     * @param physicianId the physician who ordered the series
     * @return the planned dates, in no particular order
     */
    public List<FollowUpDate> followUpDates(PeriodBounds bounds, String physicianId) {
        MapSqlParameterSource parameters = new MapSqlParameterSource()
                .addValue("physician", physicianId)
                .addValue("from", bounds.from())
                .addValue("to", bounds.to());
        List<FollowUpDate> dates = new ArrayList<>(jdbc.query(FOLLOW_UP_DATES, parameters,
                (row, number) -> new FollowUpDate(row.getObject("planned_date", LocalDate.class),
                        Optional.ofNullable(row.getObject("performed_at", LocalDateTime.class)))));
        List<ActiveSeries> active = jdbc.query(ACTIVE_SERIES, parameters, (row, number) -> new ActiveSeries(
                row.getObject("anchor_date", LocalDate.class),
                row.getInt("anchor_index"),
                Period.parse(row.getString("recurrence")),
                row.getInt("generated_count"),
                Optional.ofNullable(row.getObject("repetitions", Integer.class)),
                Optional.ofNullable(row.getObject("end_date", LocalDate.class))));
        for (ActiveSeries series : active) {
            series.datesNotGenerated(bounds.from(), bounds.to())
                    .forEach(date -> dates.add(new FollowUpDate(date, Optional.empty())));
        }
        return dates;
    }

    /**
     * Returns the priority levels in force on a day (CU-17), as {@code IConfigurationService.getPriorityLevels()}
     * would read them.
     *
     * @param today the day
     * @return the levels; empty if none is configured
     */
    public List<PriorityLevel> priorityLevels(LocalDate today) {
        List<String> values = jdbc.queryForList(PRIORITY_LEVELS, new MapSqlParameterSource("today", today),
                String.class);
        if (values.isEmpty()) {
            return List.of();
        }
        try {
            List<PriorityLevel> levels = new ArrayList<>();
            for (JsonNode level : mapper.readTree(values.get(0))) {
                levels.add(new PriorityLevel(level.path("code").asText(), level.path("rank").asInt()));
            }
            return levels;
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("The configured priority levels cannot be read", error);
        }
    }

    /**
     * Returns the requests prescribed in the period, grouped by test type (CU-22).
     *
     * @param bounds the period
     * @return the count of each test type; test types without requests are absent
     */
    public Map<String, Long> requestsByTestType(PeriodBounds bounds) {
        return counts(REQUESTS_BY_TEST_TYPE, instantBounds(bounds));
    }

    /**
     * Returns the appointments booked in the period, grouped by test type (CU-22).
     *
     * @param bounds the period
     * @return the count of each test type; test types without appointments are absent
     */
    public Map<String, Long> appointmentsByTestType(PeriodBounds bounds) {
        return counts(APPOINTMENTS_BY_TEST_TYPE, instantBounds(bounds));
    }

    /**
     * Returns the tests performed in the period, grouped by test type (CU-22). Only the first execution of a request
     * counts, as in the physician metrics.
     *
     * @param bounds the period
     * @return the count of each test type; test types without performed tests are absent
     */
    public Map<String, Long> performedTestsByTestType(PeriodBounds bounds) {
        MapSqlParameterSource parameters = new MapSqlParameterSource()
                .addValue("start", bounds.start())
                .addValue("end", bounds.end());
        return counts(PERFORMED_BY_TEST_TYPE, parameters);
    }

    /**
     * Returns the number of active users of the period (CU-22, D-66): distinct user ids with at least one audit entry
     * recorded with a role, successful or failed.
     *
     * @param bounds the period
     * @return the number of active users; 0 if there is none
     */
    public long activeUsers(PeriodBounds bounds) {
        Long total = jdbc.queryForObject(ACTIVE_USERS, instantBounds(bounds), Long.class);
        return total == null ? 0L : total;
    }

    /**
     * Returns the active users of the period by role (CU-22, D-66).
     *
     * @param bounds the period
     * @return the number of distinct active users of each role that was used; roles without activity are absent
     */
    public Map<Role, Long> activeUsersByRole(PeriodBounds bounds) {
        Map<Role, Long> counts = new EnumMap<>(Role.class);
        for (Map<String, Object> row : jdbc.queryForList(ACTIVE_USERS_BY_ROLE, instantBounds(bounds))) {
            counts.put(Role.valueOf((String) row.get("user_role")), number(row.get("total")));
        }
        return counts;
    }

    /** The bounds of a period as instants, for the columns stored with their offset ({@code Instant}). */
    private static MapSqlParameterSource instantBounds(PeriodBounds bounds) {
        return new MapSqlParameterSource()
                .addValue("start", bounds.start().atZone(PeriodBounds.HOSPITAL_ZONE).toOffsetDateTime())
                .addValue("end", bounds.end().atZone(PeriodBounds.HOSPITAL_ZONE).toOffsetDateTime());
    }

    /** Runs a query that returns a {@code test_type_code} column and a {@code total} column. */
    private Map<String, Long> counts(String sql, MapSqlParameterSource parameters) {
        Map<String, Long> counts = new HashMap<>();
        for (Map<String, Object> row : jdbc.queryForList(sql, parameters)) {
            counts.put((String) row.get("test_type_code"), number(row.get("total")));
        }
        return counts;
    }

    /** Reads a count that the database may return as an {@code Integer} or a {@code Long}. */
    private static long number(Object value) {
        return ((Number) value).longValue();
    }

    /** Reads an {@link Instant} column, whether the database keeps its offset or stores it in UTC. */
    private static Instant instant(ResultSet row, String column) throws SQLException {
        Object value = row.getObject(column);
        if (value instanceof OffsetDateTime withOffset) {
            return withOffset.toInstant();
        }
        if (value instanceof Timestamp utc) {
            return utc.toLocalDateTime().toInstant(java.time.ZoneOffset.UTC);
        }
        return row.getObject(column, OffsetDateTime.class).toInstant();
    }

    /** Include inactive catalogue entries for historical reports. */
    public boolean knownTestType(String code) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT COUNT(*) > 0 FROM test_type WHERE code = :code",
                Map.of("code", code), Boolean.class));
    }

    public List<Slot> slots(PeriodBounds bounds, OperationalReportFilter filter) {
        String sql = """
                SELECT a.room_code, a.starts_at, a.ends_at, a.status
                  FROM appointments a JOIN diagnostic_requests r ON r.id = a.request_id
                 WHERE a.starts_at >= :start AND a.starts_at < :end
                """;
        var params = new MapSqlParameterSource("start", bounds.start()).addValue("end", bounds.end());
        if (filter.testTypeCode().isPresent()) {
            sql += " AND r.test_type_code = :type";
            params.addValue("type", filter.testTypeCode().get());
        }
        if (filter.priority().isPresent()) {
            sql += " AND r.priority = :priority";
            params.addValue("priority", filter.priority().get());
        }
        return jdbc.query(sql, params, (row, index) -> new Slot(row.getString("room_code"),
                row.getObject("starts_at", LocalDateTime.class), row.getObject("ends_at", LocalDateTime.class),
                "CANCELLED".equals(row.getString("status"))));
    }

    /** Keep empty versions too, as they close the room from their effective date. */
    public List<Schedule> schedules(PeriodBounds bounds) {
        return jdbc.query("""
                SELECT parameter_key, valid_from, parameter_value FROM system_parameter
                 WHERE parameter_group = 'ROOM_SCHEDULE' AND valid_from <= :last
                 ORDER BY valid_from, id
                """, Map.of("last", bounds.to()), (row, index) -> {
            try {
                Hours[] hours = mapper.readValue(row.getString("parameter_value"), Hours[].class);
                return new Schedule(row.getString("parameter_key"), row.getObject("valid_from", LocalDate.class),
                        List.of(hours));
            } catch (JsonProcessingException error) {
                throw new IllegalStateException("Cannot read the configured room schedule", error);
            }
        });
    }
}
