package es.uclm.sescam.scheduling.api;

import es.uclm.sescam.common.api.DomainException;

/**
 * Thrown when a search of free slots is not valid: the date range is reversed, or the test type does not exist or is
 * not active. Mapped to HTTP 400.
 */
public class InvalidSlotSearchException extends DomainException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     *
     * @param message what is wrong with the search
     */
    public InvalidSlotSearchException(String message) {
        super(message);
    }
}
