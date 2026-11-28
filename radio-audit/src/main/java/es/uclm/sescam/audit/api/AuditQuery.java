package es.uclm.sescam.audit.api;

import java.time.Instant;

/**
 * Filters for {@link IAuditService#query(AuditQuery)}. A {@code null} or blank field means "no filter on that field".
 *
 * @param userId    only entries of this user id
 * @param from      only entries at or after this instant (inclusive)
 * @param to        only entries at or before this instant (inclusive)
 * @param resource  only entries whose resource starts with this text, for example {@code patient/} for every patient
 * @param action    only entries with exactly this action, for example {@code READ}; compared in upper case
 * @param patientId only entries on this patient: the resource is exactly {@code patient/<patientId>} or starts with
 *                  {@code patient/<patientId>/}, so {@code P-01} never matches {@code patient/P-010}
 */
public record AuditQuery(String userId, Instant from, Instant to, String resource, String action, String patientId) {

    /**
     * Filters without the action and patient filters, as in the first version of this record.
     *
     * @param userId   only entries of this user id
     * @param from     only entries at or after this instant (inclusive)
     * @param to       only entries at or before this instant (inclusive)
     * @param resource only entries whose resource starts with this text
     */
    public AuditQuery(String userId, Instant from, Instant to, String resource) {
        this(userId, from, to, resource, null, null);
    }

    /**
     * Returns a query without filters.
     *
     * @return a query that matches every entry
     */
    public static AuditQuery all() {
        return new AuditQuery(null, null, null, null, null, null);
    }
}
