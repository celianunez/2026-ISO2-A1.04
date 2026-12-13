package es.uclm.sescam.feedback.infrastructure;

import es.uclm.sescam.feedback.domain.FeedbackSurvey;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/**
 * Store of the satisfaction surveys of the patients (CU-04). There is at most one survey per request (D-64).
 *
 * <p>The name of the store carries the module so it never collides with the bean of another store of the application.
 */
public interface FeedbackSurveyRepository extends JpaRepository<FeedbackSurvey, Long> {

    /**
     * @param requestId identifier of the completed request
     * @return {@code true} when the survey of that request is already answered
     */
    boolean existsByRequestId(long requestId);

    /**
     * @param requestId identifier of the completed request
     * @return the survey of that request, or empty when it is not answered yet
     */
    Optional<FeedbackSurvey> findByRequestId(long requestId);
}
