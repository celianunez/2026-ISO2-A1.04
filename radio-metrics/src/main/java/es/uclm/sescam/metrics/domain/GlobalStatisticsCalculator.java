package es.uclm.sescam.metrics.domain;

import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.metrics.api.CountByRoleDto;
import es.uclm.sescam.metrics.api.CountByTestTypeDto;
import es.uclm.sescam.metrics.api.GlobalStatisticsDto;
import es.uclm.sescam.metrics.api.MetricsPeriod;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * The aggregations of the global statistics (CU-22, D-11, D-66). It joins the per-test-type counts read by
 * {@code MetricsQueries}, so a test type that only has requests, only appointments or only performed tests still
 * appears once, and orders the result. The totals are the sums of the breakdown, so the screen and the export always
 * hold the same figures.
 */
public final class GlobalStatisticsCalculator {

    private GlobalStatisticsCalculator() {
    }

    /**
     * Builds the statistics of a period.
     *
     * @param period                  the period, already checked
     * @param activeUsers             distinct active users of the period (D-66)
     * @param requestsByTestType      requests prescribed in the period, by test type code
     * @param appointmentsByTestType  appointments booked in the period, by test type code
     * @param performedByTestType     tests performed in the period, by test type code
     * @param activeUsersByRole       active users of the period, by role; a user with two roles counts in both rows
     * @return the statistics, with the test types sorted by code and the roles in the order of {@link Role}
     */
    public static GlobalStatisticsDto compute(MetricsPeriod period, long activeUsers,
            Map<String, Long> requestsByTestType, Map<String, Long> appointmentsByTestType,
            Map<String, Long> performedByTestType, Map<Role, Long> activeUsersByRole) {
        TreeSet<String> codes = new TreeSet<>();
        codes.addAll(requestsByTestType.keySet());
        codes.addAll(appointmentsByTestType.keySet());
        codes.addAll(performedByTestType.keySet());
        List<CountByTestTypeDto> byTestType = new ArrayList<>();
        long requests = 0;
        long appointments = 0;
        long performed = 0;
        for (String code : codes) {
            long requested = requestsByTestType.getOrDefault(code, 0L);
            long booked = appointmentsByTestType.getOrDefault(code, 0L);
            long done = performedByTestType.getOrDefault(code, 0L);
            byTestType.add(new CountByTestTypeDto(code, requested, booked, done));
            requests += requested;
            appointments += booked;
            performed += done;
        }
        List<CountByRoleDto> byRole = new ArrayList<>();
        for (Role role : Role.values()) {
            Long users = activeUsersByRole.get(role);
            if (users != null) {
                byRole.add(new CountByRoleDto(role, users));
            }
        }
        return new GlobalStatisticsDto(period, activeUsers, requests, appointments, performed, byTestType, byRole);
    }
}
