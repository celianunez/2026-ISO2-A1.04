package es.uclm.sescam.metrics;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.test.context.support.WithMockUser;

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
