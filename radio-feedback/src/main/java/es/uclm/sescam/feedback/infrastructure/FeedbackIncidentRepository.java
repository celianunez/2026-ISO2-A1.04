package es.uclm.sescam.feedback.infrastructure;

import es.uclm.sescam.feedback.domain.FeedbackIncident;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/**
 * Store of the incidents of the patients (CU-04).
 */
public interface FeedbackIncidentRepository extends JpaRepository<FeedbackIncident, Long> {

    /**
     * The incidents of a patient, newest first; the identifier breaks the tie between two incidents of the same
     * instant.
     *
     * @param patientId health card number of the patient (D-44)
     * @return the incidents of the patient, or an empty list if they have none
     */
    List<FeedbackIncident> findByPatientIdOrderByCreatedAtDescIdDesc(String patientId);
}
