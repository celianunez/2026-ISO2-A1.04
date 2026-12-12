package es.uclm.sescam.metrics.api;

import es.uclm.sescam.common.api.Role;

/**
 * Active users of one role in the period (CU-22, D-66): distinct users with at least one audit entry recorded with
 * that role. A user who acted with two roles counts once in each of their rows, so the rows may add up to more than
 * {@link GlobalStatisticsDto#activeUsers()}.
 *
 * @param role        the role
 * @param activeUsers number of distinct active users with that role
 */
public record CountByRoleDto(Role role, long activeUsers) {
}
