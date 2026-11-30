package es.uclm.sescam.audit.infrastructure;

import es.uclm.sescam.audit.domain.AuditEntry;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

/**
 * Storage of the audit log. It extends the marker {@link Repository} (not {@code CrudRepository} or
 * {@code JpaRepository}) so that it exposes <strong>only</strong> {@code save} and queries: no update and no
 * delete method exists (D-10).
 */
public interface AuditRepository extends Repository<AuditEntry, Long> {

    /**
     * Stores a new entry.
     *
     * @param entry the entry to store
     * @return the stored entry, with its identifier
     */
    AuditEntry save(AuditEntry entry);

    /**
     * Finds the entries that match every filter, newest first. A {@code null} user or action is ignored.
     *
     * @param userId          exact user identifier, or {@code null}
     * @param from            lower bound of the timestamp (inclusive)
     * @param to              upper bound of the timestamp (inclusive)
     * @param resourcePattern LIKE pattern for the resource, already escaped with {@code !} and ending in
     *                        {@code %}; {@code %} matches everything
     * @param action          exact action, already in upper case, or {@code null}
     * @param patientResource exact resource of a patient ({@code patient/<id>}), or {@code null}
     * @param patientChildren LIKE pattern for the resources under that patient ({@code patient/<id>/%}, escaped with
     *                        {@code !}); used only when {@code patientResource} is not {@code null}
     * @return matching entries, newest first
     */
    @Query("""
            select e from AuditEntry e
            where (:userId is null or e.userId = :userId)
              and e.timestamp >= :from
              and e.timestamp <= :to
              and e.resource like :resourcePattern escape '!'
              and (:action is null or e.action = :action)
              and (:patientResource is null
                   or e.resource = :patientResource
                   or e.resource like :patientChildren escape '!')
            order by e.timestamp desc, e.id desc
            """)
    List<AuditEntry> search(@Param("userId") String userId,
            @Param("from") Instant from,
            @Param("to") Instant to,
            @Param("resourcePattern") String resourcePattern,
            @Param("action") String action,
            @Param("patientResource") String patientResource,
            @Param("patientChildren") String patientChildren);
}
