package es.uclm.sescam.feedback.api;

import java.util.Optional;

/**
 * The answers of the satisfaction survey of one completed test (A1 of CU-04, D-64): three fixed questions rated from
 * {@link IFeedbackService#MIN_RATING} to {@link IFeedbackService#MAX_RATING} and an optional comment.
 *
 * @param punctuality how punctual the appointment was
 * @param treatment   how the patient was treated by the staff
 * @param information how clear the information received was (preparation, result, next steps)
 * @param comment     free comment; empty when the patient writes none, at most
 *                    {@link IFeedbackService#MAX_COMMENT_LENGTH} characters after trimming
 */
public record SurveyAnswersDto(int punctuality, int treatment, int information, Optional<String> comment) {

    /** An absent comment is an empty {@link Optional}, never {@code null}. */
    public SurveyAnswersDto {
        comment = comment == null ? Optional.empty() : comment;
    }
}
