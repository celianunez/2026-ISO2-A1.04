package es.uclm.sescam.patient.api;

import es.uclm.sescam.common.api.DomainException;

/**
 * Thrown when a mandatory field of a patient is missing or a value is not valid. Mapped to HTTP 400. The field lets
 * the client mark the input that is wrong.
 */
public class InvalidPatientException extends DomainException {

    private static final long serialVersionUID = 1L;

    private final String field;

    /**
     * Creates the exception.
     *
     * @param field   name of the wrong field, as in {@link PatientDataDto} (for example {@code name})
     * @param message what is wrong
     */
    public InvalidPatientException(String field, String message) {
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
