package es.uclm.sescam.feedback.api;

import es.uclm.sescam.common.api.DomainException;

/**
 * Thrown when the patient answers the survey of a test whose survey is already answered (E2 of CU-04, one survey per
 * completed test, D-64). Mapped to HTTP 409.
 */
public class SurveyAlreadyAnsweredException extends DomainException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     *
     * @param requestId identifier of the request whose survey is already answered
     */
    public SurveyAlreadyAnsweredException(long requestId) {
        super("The survey of request " + requestId + " is already answered");
    }
}
