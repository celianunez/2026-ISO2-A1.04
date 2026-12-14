package es.uclm.sescam.feedback.api;

import es.uclm.sescam.common.api.DomainException;

/**
 * Thrown when an incident or a survey is invalid (E1 and E2 of CU-04): a blank or too long description or comment,
 * a rating out of range, an appointment that does not exist or is of another patient, or a request of the patient
 * that is not completed yet. Mapped to HTTP 400; the field lets the client mark the input.
 */
public class InvalidFeedbackException extends DomainException {

    private static final long serialVersionUID = 1L;

    private final String field;

    /**
     * Creates the exception.
     *
     * @param field   name of the wrong field, as in {@link NewIncidentDto} or {@link SurveyAnswersDto}, or
     *                {@code requestId}
     * @param message what is wrong
     */
    public InvalidFeedbackException(String field, String message) {
        super(message);
        this.field = field;
    }

    /**
     * Returns the field that is wrong.
     *
     * @return the name of the field
     */
    public String field() {
        return field;
    }
}
