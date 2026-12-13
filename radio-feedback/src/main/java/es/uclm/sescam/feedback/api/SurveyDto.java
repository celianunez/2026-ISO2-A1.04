package es.uclm.sescam.feedback.api;

import java.time.Instant;

/**
 * A satisfaction survey answered by a patient (A1 of CU-04). There is at most one per completed test (D-64).
 *
 * @param requestId  identifier of the completed request the survey is about
 * @param answers    the answers, with the comment trimmed
 * @param answeredAt when it was answered
 */
public record SurveyDto(long requestId, SurveyAnswersDto answers, Instant answeredAt) {
}
