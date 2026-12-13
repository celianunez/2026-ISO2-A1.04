package es.uclm.sescam.feedback.domain;

import es.uclm.sescam.feedback.api.SurveyAnswersDto;
import es.uclm.sescam.feedback.api.SurveyDto;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;
import java.util.Optional;

/**
 * The satisfaction survey answered by a patient about one completed test (CU-04, D-64).
 *
 * <p>There is at most one survey per request: the unique constraint of {@code request_id} is the last line of defence
 * when two answers of the same test arrive at the same time.
 *
 * <p>The name of the entity carries the module, like the incident, so the entity names of a persistence unit are
 * always distinct.
 */
@Entity
@Table(name = "feedback_surveys", uniqueConstraints = @UniqueConstraint(columnNames = {"request_id"}))
public class FeedbackSurvey {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false)
    private long requestId;

    @Column(length = 192, nullable = false, updatable = false)
    private String patientId;

    @Column(nullable = false, updatable = false)
    private int punctuality;

    @Column(nullable = false, updatable = false)
    private int treatment;

    @Column(nullable = false, updatable = false)
    private int information;

    @Lob
    @Column(updatable = false)
    private String comment;

    @Column(nullable = false, updatable = false)
    private Instant answeredAt;

    protected FeedbackSurvey() {
    }

    private FeedbackSurvey(long requestId, String patientId, int punctuality, int treatment, int information,
            String comment, Instant answeredAt) {
        this.requestId = requestId;
        this.patientId = patientId;
        this.punctuality = punctuality;
        this.treatment = treatment;
        this.information = information;
        this.comment = comment;
        this.answeredAt = answeredAt;
    }

    /**
     * Creates the survey of a completed test. The ratings must already be validated and the comment trimmed.
     *
     * @param requestId  the completed request the survey is about
     * @param patientId  health card number of the patient who answered it (D-44)
     * @param answers    the three ratings and the comment, already validated
     * @param answeredAt when it was answered
     * @return the survey to store
     */
    public static FeedbackSurvey answer(long requestId, String patientId, SurveyAnswersDto answers, String comment,
            Instant answeredAt) {
        return new FeedbackSurvey(requestId, patientId, answers.punctuality(), answers.treatment(), answers.information(),
                comment, answeredAt);
    }

    /**
     * @return the survey as the client receives it
     */
    public SurveyDto toDto() {
        return new SurveyDto(requestId, new SurveyAnswersDto(punctuality, treatment, information,
                Optional.ofNullable(comment)), answeredAt);
    }

    /**
     * @return the identifier of the survey
     */
    public Long getId() {
        return id;
    }

    /**
     * @return the completed request the survey is about
     */
    public long getRequestId() {
        return requestId;
    }

    /**
     * @return the health card number of the patient who answered it
     */
    public String getPatientId() {
        return patientId;
    }

    /**
     * @return the rating of the punctuality
     */
    public int getPunctuality() {
        return punctuality;
    }

    /**
     * @return the rating of the treatment
     */
    public int getTreatment() {
        return treatment;
    }

    /**
     * @return the rating of the information
     */
    public int getInformation() {
        return information;
    }

    /**
     * @return the free comment, or {@code null} when the patient wrote none
     */
    public String getComment() {
        return comment;
    }

    /**
     * @return when it was answered
     */
    public Instant getAnsweredAt() {
        return answeredAt;
    }
}
