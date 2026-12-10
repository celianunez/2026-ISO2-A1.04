package es.uclm.sescam.request.infrastructure;

import es.uclm.sescam.request.domain.FollowUpOccurrence;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/** Stores the dates of the follow-up series whose request has been created (CU-07, D-51). */
public interface FollowUpOccurrenceRepository extends JpaRepository<FollowUpOccurrence, Long> {

    /**
     * The generated dates of a series, in order.
     *
     * @param seriesId identifier of the series
     * @return its generated dates
     */
    List<FollowUpOccurrence> findBySeriesIdOrderByIndexAsc(long seriesId);
}
