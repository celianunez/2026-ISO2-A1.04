package es.uclm.sescam.metrics.infrastructure;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import es.uclm.sescam.metrics.domain.ActiveSeries;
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
import java.util.List;
import java.util.Optional;

/**
 * The read-only queries of the metrics engine (D-63, the exception of D-06): plain {@code SELECT}s on the tables of
 * {@code radio-request}, {@code radio-execution}, {@code radio-catalogue} and {@code radio-configuration}. Nothing is
 * ever written here. The column names are the ones Hibernate gives to the entities of those modules; the integration
 * test {@code MetricsIT} of {@code radio-app} runs these queries on the real schema.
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
}
