package es.uclm.sescam.request.infrastructure;

import es.uclm.sescam.request.api.SeriesStatus;
import es.uclm.sescam.request.domain.FollowUpSeries;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

/** Stores the follow-up series (CU-07, D-51). */
public interface FollowUpSeriesRepository extends JpaRepository<FollowUpSeries, Long> {

    /**
     * The series of a physician, newest first.
     *
     * @param physicianId the physician who ordered them
     * @return their series
     */
    List<FollowUpSeries> findByPhysicianIdOrderByCreatedAtDescIdDesc(String physicianId);

    /**
     * The identifiers of the series in a status, oldest first, so the timer generates each one in its own
     * transaction.
     *
     * @param status the status
     * @return the identifiers
     */
    @Query("select s.id from FollowUpSeries s where s.status = :status order by s.id")
    List<Long> findIdsByStatus(@Param("status") SeriesStatus status);

    /**
     * The series of a patient in a status, oldest first, as the calendar of CU-05 shows them (D-65).
     *
     * @param patientId the patient of the session
     * @param status the status
     * @return the matching series
     */
    List<FollowUpSeries> findByPatientIdAndStatusOrderByCreatedAtAscIdAsc(String patientId, SeriesStatus status);
}
