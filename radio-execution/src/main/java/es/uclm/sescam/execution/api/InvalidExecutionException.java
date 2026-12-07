package es.uclm.sescam.execution.api;

import es.uclm.sescam.common.api.DomainException;

/**
 * Thrown when the data of an execution or an incident are invalid (E2 of CU-10): a mandatory field is missing, the end
 * is not after the start, or a time is in the future. Mapped to HTTP 400; the field lets the client mark the input.
 */
public class InvalidExecutionException extends DomainException {

    private static final long serialVersionUID = 1L;

    private final String field;

    /**
     * Creates the exception.
     *
     * @param field   name of the wrong field, as in {@link ExecutionData} or {@link IncidentData}
     * @param message what is wrong
     */
    public InvalidExecutionException(String field, String message) {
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
