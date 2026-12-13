package es.uclm.sescam.metrics;

import es.uclm.sescam.metrics.domain.PeriodBounds;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;

/**
 * Common fixtures of the CU-11-S tests: the engine and the audit on H2, with fictitious requests written straight into
 * the test copy of the tables of the other modules (fresh before each test).
 */
@SpringBootTest(classes = MetricsTestApplication.class,
        properties = {"spring.jpa.hibernate.ddl-auto=create-drop", "spring.jpa.open-in-view=false",
                "spring.datasource.url=jdbc:h2:mem:metrics-test;DB_CLOSE_DELAY=-1;DATABASE_TO_UPPER=FALSE"})
@AutoConfigureMockMvc
@Sql("/metrics-schema.sql")
public abstract class MetricsTestSupport {

    protected static final String PHYSICIAN = "physician01";
    protected static final String OTHER_PHYSICIAN = "physician02";
    protected static final String PATIENT = "DEMO-PATIENT-001";
    protected static final String RX = "RX-THORAX";
    protected static final String CT = "CT-HEAD";
    protected static final String LEVELS = "[{\"code\":\"URGENT\",\"name\":\"Urgent\",\"rank\":1},"
            + "{\"code\":\"PREFERENTIAL\",\"name\":\"Preferential\",\"rank\":2},"
            + "{\"code\":\"ROUTINE\",\"name\":\"Routine\",\"rank\":3}]";

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected JdbcTemplate jdbc;

    private long nextAppointment = 1;

    /** The test types and the three demo priority levels, in force since 01/11/2026. */
    protected void catalogueAndLevels() {
        jdbc.update("INSERT INTO test_type (code, modality) VALUES (?, 'XRAY'), (?, 'CT')", RX, CT);
        jdbc.update("INSERT INTO system_parameter (parameter_group, parameter_key, valid_from, parameter_value) "
                + "VALUES ('PRIORITY_LEVELS', 'global', ?, ?)", LocalDate.of(2026, 11, 1), LEVELS);
    }

    /**
     * Writes a request.
     *
     * @param prescribedAt when it was prescribed, local time of the hospital
     */
    protected void request(long id, String physician, String priority, String testType, LocalDateTime prescribedAt) {
        OffsetDateTime created = prescribedAt.atZone(PeriodBounds.HOSPITAL_ZONE).toOffsetDateTime();
        jdbc.update("INSERT INTO diagnostic_requests (id, patient_id, test_type_code, priority, status, physician_id, "
                + "created_at) VALUES (?, ?, ?, ?, 'PERFORMED', ?, ?)", id, PATIENT, testType, priority, physician,
                created);
    }

    /**
     * Writes an execution of a request.
     *
     * @param actualStart local time of the hospital
     */
    protected void execution(long requestId, LocalDateTime actualStart, String room) {
        jdbc.update("INSERT INTO executions (request_id, appointment_id, actual_start, room_or_equipment) "
                + "VALUES (?, ?, ?, ?)", requestId, nextAppointment++, actualStart, room);
    }

    /**
     * Writes an appointment of a request.
     *
     * @param bookedAt when it was booked, local time of the hospital
     */
    protected void appointment(long requestId, String testType, LocalDateTime bookedAt) {
        jdbc.update("INSERT INTO appointments (version, request_id, patient_id, test_type_code, room_code, starts_at,"
                + " ends_at, booked_at, status) VALUES (0, ?, ?, ?, 'ROOM-1', ?, ?, ?, 'BOOKED')", requestId,
                PATIENT, testType, bookedAt.plusDays(1), bookedAt.plusDays(1).plusMinutes(15),
                bookedAt.atZone(PeriodBounds.HOSPITAL_ZONE).toOffsetDateTime());
    }

    /**
     * Writes an entry of the audit log (CU-19) with a fixed timestamp, for the active users of CU-22 (D-66).
     *
     * @param occurredAt local time of the hospital
     * @param role       role of the action, or {@code null} when nobody was authenticated
     */
    protected void auditEntry(LocalDateTime occurredAt, String userId, String role, String action, String result) {
        jdbc.update("INSERT INTO audit_entry (occurred_at, user_id, user_role, action, resource, result)"
                        + " VALUES (?, ?, ?, ?, 'test/resource', ?)",
                occurredAt.atZone(PeriodBounds.HOSPITAL_ZONE).toOffsetDateTime(), userId, role, action, result);
    }

    /** Writes a finished series: every date has its request, written with {@link #plannedDate}. */
    protected void series(long id, String physician) {
        series(id, physician, "FINISHED", "P1W", LocalDate.of(2026, 12, 1), 0, 0);
    }

    /**
     * Writes a series of CU-07 with its recurrence.
     *
     * @param status      {@code ACTIVE}, {@code SUSPENDED} or {@code FINISHED}
     * @param interval    ISO-8601 period between two dates, such as {@code P1W}
     * @param firstDate   first planned date
     * @param generated   number of dates whose request has been created
     * @param repetitions number of dates of the series
     */
    protected void series(long id, String physician, String status, String interval, LocalDate firstDate,
            int generated, int repetitions) {
        jdbc.update("INSERT INTO follow_up_series (id, physician_id, status, recurrence, anchor_date, anchor_index, "
                + "generated_count, repetitions) VALUES (?, ?, ?, ?, ?, 0, ?, ?)", id, physician, status, interval,
                firstDate, generated, repetitions);
    }

    protected void plannedDate(long seriesId, LocalDate date, long requestId) {
        jdbc.update("INSERT INTO follow_up_occurrences (series_id, planned_date, request_id) VALUES (?, ?, ?)",
                seriesId, date, requestId);
    }

    protected static LocalDateTime at(int month, int day, int hour) {
        return LocalDateTime.of(2026, month, day, hour, 0);
    }
}
