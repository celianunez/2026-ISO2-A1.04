package es.uclm.sescam.metrics;

import es.uclm.sescam.metrics.domain.PeriodBounds;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.test.context.support.WithMockUser;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class OperationalReportControllerTest extends MetricsTestSupport {
    private static final String URL = "/api/metrics/operational";
    private static final String EXPORT = URL + "/export";
    private static final String DAY = "?from=2026-12-01&to=2026-12-01";

    @BeforeEach
    void configure() {
        catalogueAndLevels();
        for (String room : List.of("ROOM-2", "ROOM-1")) {
            jdbc.update("INSERT INTO system_parameter (parameter_group, parameter_key, valid_from, parameter_value) "
                    + "VALUES ('ROOM_SCHEDULE', ?, '2026-12-01', ?)", room,
                    """
                    [{"weekday":"TUESDAY","opening":"09:00","closing":"10:00"}]
                    """);
        }
    }

    private void data() {
        request(1, PHYSICIAN, "URGENT", RX, at(11, 30, 9));
        request(2, PHYSICIAN, "ROUTINE", CT, at(11, 29, 9));
        request(3, PHYSICIAN, "URGENT", CT, at(11, 30, 9));
        appointment(1, RX, at(11, 30, 9));
        appointment(2, CT, at(11, 30, 9));
        appointment(3, CT, at(11, 30, 9));
        jdbc.update("UPDATE appointments SET room_code='ROOM-2' WHERE request_id=2");
        jdbc.update("UPDATE appointments SET status='CANCELLED' WHERE request_id=3");
        execution(1, at(12, 1, 9), "ROOM-1");
        execution(1, at(12, 1, 10), "ROOM-1");
        execution(2, at(12, 1, 9), "ROOM-2");
    }

    @Test
    @WithMockUser(roles = "ADMISSIONS")
    void consultationAndExportAgreeAndHaveSeparateAuditEntries() throws Exception {
        data();
        mvc.perform(get(URL + DAY)).andExpect(status().isOk())
                .andExpect(jsonPath("$.occupancy[0].roomCode").value("ROOM-1"))
                .andExpect(jsonPath("$.occupancy[0].bookedMinutes").value(15))
                .andExpect(jsonPath("$.occupancy[1].openMinutes").value(60))
                .andExpect(jsonPath("$.occupancy[1].occupancyPercentage").value(25.0))
                .andExpect(jsonPath("$.averageWaitDays").value(1.5))
                .andExpect(jsonPath("$.appointments").value(3))
                .andExpect(jsonPath("$.cancelled").value(1))
                .andExpect(jsonPath("$.cancellationRate").value(33.33));
        mvc.perform(get(EXPORT + DAY)).andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("operational-report-")))
                .andExpect(content().string("""
                        Kind,Metric,Scope,Value
                        Room,BookedMinutes,"ROOM-1",15
                        Room,OpenMinutes,"ROOM-1",60
                        Room,OccupancyPercentage,"ROOM-1",25.00
                        Room,BookedMinutes,"ROOM-2",15
                        Room,OpenMinutes,"ROOM-2",60
                        Room,OccupancyPercentage,"ROOM-2",25.00
                        Report,AverageWaitDays,,1.50
                        Report,Appointments,,3
                        Report,Cancelled,,1
                        Report,CancellationRate,,33.33
                        """));
        assertThat(jdbc.queryForList("SELECT resource FROM audit_entry WHERE action='READ'", String.class))
                .containsExactlyInAnyOrder("metrics/operational/2026-12-01/2026-12-01",
                        "metrics/operational/export/2026-12-01/2026-12-01");
    }

    @Test
    @WithMockUser(roles = "ADMISSIONS")
    void combinesBothFiltersWithoutReducingCapacity() throws Exception {
        data();
        mvc.perform(get(URL + DAY).param("testTypeCode", CT).param("priority", "URGENT"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.appointments").value(1))
                .andExpect(jsonPath("$.cancellationRate").value(100.0))
                .andExpect(jsonPath("$.occupancy[0].occupancyPercentage").value(0.0))
                .andExpect(jsonPath("$.averageWaitDays").doesNotExist());
    }

    @Test
    @WithMockUser(roles = "ADMISSIONS")
    void retainsConfiguredRoomsAndDistinguishesZeroFromMissing() throws Exception {
        mvc.perform(get(URL)).andExpect(status().isOk())
                .andExpect(jsonPath("$.filter.period.from").value("2026-11-13"))
                .andExpect(jsonPath("$.occupancy[1].bookedMinutes").value(0))
                .andExpect(jsonPath("$.cancellationRate").doesNotExist());
        mvc.perform(get(EXPORT + DAY)).andExpect(content().string(containsString("Report,CancellationRate,,\n")));
    }

    @Test
    @WithMockUser(roles = "ADMISSIONS")
    void invalidFilters() throws Exception {
        for (String path : List.of(URL, EXPORT)) {
            for (String field : List.of("testTypeCode", "priority")) {
                mvc.perform(get(path).param(field, "UNKNOWN")).andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.field").value(field));
            }
            mvc.perform(get(path).param("from", "2026-12-02").param("to", "2026-12-01"))
                    .andExpect(status().isBadRequest());
        }
    }

    /**
     * Only the part of a booking inside the opening hours counts: 08:45-09:15 in a room open 09:00-10:00 books 15 of
     * its 60 minutes.
     */
    @Test
    @WithMockUser(roles = "ADMISSIONS")
    void aBookingOutsideTheOpeningHoursCountsOnlyInside() throws Exception {
        booking(1, "ROOM-1", at(12, 1, 8).plusMinutes(45), at(12, 1, 9).plusMinutes(15));
        mvc.perform(get(URL + DAY)).andExpect(status().isOk())
                .andExpect(jsonPath("$.occupancy[0].roomCode").value("ROOM-1"))
                .andExpect(jsonPath("$.occupancy[0].bookedMinutes").value(15))
                .andExpect(jsonPath("$.occupancy[0].openMinutes").value(60))
                .andExpect(jsonPath("$.occupancy[0].occupancyPercentage").value(25.0));
    }

    /** Two overlapping bookings of one room count each minute once: 09:00-09:30 and 09:15-09:45 book 45 minutes. */
    @Test
    @WithMockUser(roles = "ADMISSIONS")
    void overlappingBookingsCountEachMinuteOnce() throws Exception {
        booking(1, "ROOM-1", at(12, 1, 9), at(12, 1, 9).plusMinutes(30));
        booking(2, "ROOM-1", at(12, 1, 9).plusMinutes(15), at(12, 1, 9).plusMinutes(45));
        mvc.perform(get(URL + DAY)).andExpect(status().isOk())
                .andExpect(jsonPath("$.appointments").value(2))
                .andExpect(jsonPath("$.occupancy[0].bookedMinutes").value(45))
                .andExpect(jsonPath("$.occupancy[0].occupancyPercentage").value(75.0));
    }

    /**
     * Each day uses the schedule in force on it: ROOM-1 is open 09:00-10:00 on Tuesday 01/12 and 09:00-09:30 from
     * 08/12, so the two Tuesdays give 60 + 30 open minutes; ROOM-2 keeps 60 + 60.
     */
    @Test
    @WithMockUser(roles = "ADMISSIONS")
    void aScheduleChangeInsideThePeriodAppliesFromItsDate() throws Exception {
        jdbc.update("INSERT INTO system_parameter (parameter_group, parameter_key, valid_from, parameter_value) "
                + "VALUES ('ROOM_SCHEDULE', 'ROOM-1', '2026-12-08', ?)",
                "[{\"weekday\":\"TUESDAY\",\"opening\":\"09:00\",\"closing\":\"09:30\"}]");
        mvc.perform(get(URL).param("from", "2026-12-01").param("to", "2026-12-08")).andExpect(status().isOk())
                .andExpect(jsonPath("$.occupancy[0].roomCode").value("ROOM-1"))
                .andExpect(jsonPath("$.occupancy[0].openMinutes").value(90))
                .andExpect(jsonPath("$.occupancy[1].roomCode").value("ROOM-2"))
                .andExpect(jsonPath("$.occupancy[1].openMinutes").value(120));
    }

    /** Writes a request and its booked appointment in a room, with the given local start and end. */
    private void booking(long requestId, String room, LocalDateTime start, LocalDateTime end) {
        request(requestId, PHYSICIAN, "ROUTINE", RX, at(11, 30, 9));
        jdbc.update("INSERT INTO appointments (version, request_id, patient_id, test_type_code, room_code, starts_at,"
                + " ends_at, booked_at, status) VALUES (0, ?, ?, ?, ?, ?, ?, ?, 'BOOKED')", requestId, PATIENT, RX,
                room, start, end, at(11, 30, 9).atZone(PeriodBounds.HOSPITAL_ZONE).toOffsetDateTime());
    }

    @Test
    void anonymous() throws Exception {
        mvc.perform(get(URL)).andExpect(status().isUnauthorized());
        mvc.perform(get(EXPORT)).andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(roles = "ADMINISTRATOR")
    void wrongRole() throws Exception {
        mvc.perform(get(URL)).andExpect(status().isForbidden());
        mvc.perform(get(EXPORT)).andExpect(status().isForbidden());
    }
}
