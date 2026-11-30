package es.uclm.sescam.request.api;

import es.uclm.sescam.common.api.DomainException;

/**
 * Thrown when a request cannot be created: a mandatory field is missing, the patient does not exist or is inactive,
 * the test type cannot be requested or the priority is not a configured level. Mapped to HTTP 400. The field lets
 * the client mark the input that is wrong.
 */
public class InvalidRequestException extends DomainException {

    private static final long serialVersionUID = 1L;

    private final String field;

    /**
     * Creates the exception.
     *
     * @param field   name of the wrong field, as in {@link NewRequestDto} (for example {@code patientId})
     * @param message what is wrong
     */
    public InvalidRequestException(String field, String message) {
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
