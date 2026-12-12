package es.uclm.sescam.metrics.api;

import java.util.List;

/**
 * Global statistics of the system (CU-22). Counts only, never personal data (D-66).
 *
 * @param period         the period of the statistics
 * @param activeUsers    distinct users with at least one audit entry in the period recorded with a role (CU-19,
 *                       D-66), counted once whatever their roles; {@code anonymous} and the {@code system} timer are
 *                       never counted
 * @param requests       requests prescribed in the period
 * @param appointments   appointments booked in the period
 * @param performedTests tests performed in the period
 * @param byTestType     the same counts by test type
 * @param byRole         active users by role
 */
public record GlobalStatisticsDto(MetricsPeriod period, long activeUsers, long requests, long appointments,
                                  long performedTests, List<CountByTestTypeDto> byTestType,
                                  List<CountByRoleDto> byRole) {

    /** Copies the lists, so the record stays immutable. */
    public GlobalStatisticsDto {
        byTestType = List.copyOf(byTestType);
        byRole = List.copyOf(byRole);
    }
}
