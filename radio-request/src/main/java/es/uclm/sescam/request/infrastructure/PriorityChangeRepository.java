package es.uclm.sescam.request.infrastructure;

import es.uclm.sescam.request.domain.PriorityChange;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/** Stores the priority changes of the requests (CU-15, D-54). */
public interface PriorityChangeRepository extends JpaRepository<PriorityChange, Long> {

    /**
     * The changes of a request, oldest first.
     *
     * @param requestId identifier of the request
     * @return its changes
     */
    List<PriorityChange> findByRequestIdOrderByChangedAtAscIdAsc(long requestId);
}
