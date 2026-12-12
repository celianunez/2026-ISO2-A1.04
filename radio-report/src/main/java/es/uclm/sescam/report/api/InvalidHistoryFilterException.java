package es.uclm.sescam.report.api;

import es.uclm.sescam.common.api.DomainException;

/**
 * Thrown when the filter of the test history is invalid: the end of the period is before its start. Mapped to HTTP
 * 400; the field lets the client mark the input.
 */
public class InvalidHistoryFilterException extends DomainException {

    private static final long serialVersionUID = 1L;

    private final String field;

    /**
     * Creates the exception.
     *
     * @param field   name of the wrong field, as in {@link HistoryFilter}
     * @param message what is wrong
     */
    public InvalidHistoryFilterException(String field, String message) {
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
