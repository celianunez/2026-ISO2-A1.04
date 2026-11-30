package es.uclm.sescam.patient.api;

import es.uclm.sescam.common.api.DomainException;

/**
 * Thrown when a patient is registered with an identifier that already exists. Mapped to HTTP 400.
 */
public class DuplicatePatientException extends DomainException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     *
     * @param identifier the repeated identifier
     */
    public DuplicatePatientException(String identifier) {
        super("A patient with identifier " + identifier + " already exists");
    }
}
