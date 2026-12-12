package es.uclm.sescam.metrics.api;

import es.uclm.sescam.common.api.Role;

/**
 * Active users of one role in the period (CU-22): users with at least one audited action of that role (D-66).
 *
 * @param role        the role
 * @param activeUsers number of distinct active users with that role
 */
public record CountByRoleDto(Role role, long activeUsers) {
}
