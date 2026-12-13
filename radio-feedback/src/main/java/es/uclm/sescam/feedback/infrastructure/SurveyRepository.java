package es.uclm.sescam.feedback.infrastructure;

import es.uclm.sescam.feedback.domain.Survey;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/**
 * Store of the satisfaction surveys of the patients (CU-04). There is at most one survey per request (D-64).
 */
public interface SurveyRepository extends JpaRepository<Survey, Long> {

    /**
     * @param requestId identifier of the completed request
     * @return {@code true} when the survey of that request is already answered
     */
    boolean existsByRequestId(long requestId);

    /**
     * @param requestId identifier of the completed request
     * @return the survey of that request, or empty when it is not answered yet
     */
    Optional<Survey> findByRequestId(long requestId);
}
