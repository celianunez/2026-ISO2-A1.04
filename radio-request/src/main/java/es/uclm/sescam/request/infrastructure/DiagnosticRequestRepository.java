package es.uclm.sescam.request.infrastructure;

import es.uclm.sescam.request.api.RequestStatus;
import es.uclm.sescam.request.domain.DiagnosticRequest;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

/** Stores the diagnostic requests; only {@code radio-request} reads these tables (D-06). */
public interface DiagnosticRequestRepository extends JpaRepository<DiagnosticRequest, Long> {

    /**
     * Requests that match every non-null filter, newest first.
     *
     * @param physicianId only the requests of this physician, or {@code null}
     * @param patientId   only the requests of this patient, or {@code null}
     * @param status      only the requests in this status, or {@code null}
     * @param priority    only the requests with this priority code, or {@code null}
     * @return the matching requests
     */
    @Query("""
            select r from DiagnosticRequest r
            where (:physicianId is null or r.physicianId = :physicianId)
              and (:patientId is null or r.patientId = :patientId)
              and (:status is null or r.status = :status)
              and (:priority is null or r.priority = :priority)
            order by r.createdAt desc, r.id desc
            """)
    List<DiagnosticRequest> search(@Param("physicianId") String physicianId, @Param("patientId") String patientId,
            @Param("status") RequestStatus status, @Param("priority") String priority);

    /**
     * Requests in a status, oldest first.
     *
     * @param status the status
     * @return the requests in that status
     */
    List<DiagnosticRequest> findByStatusOrderByCreatedAtAscIdAsc(RequestStatus status);
}
