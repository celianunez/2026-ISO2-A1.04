package es.uclm.sescam.metrics.api;

import es.uclm.sescam.common.api.DomainException;

/**
 * Thrown when the period or a filter of the metrics is invalid (E1 of CU-11, CU-16 and CU-22): the end is before the
 * start, the period is longer than {@link IMetricsService#MAX_PERIOD_DAYS} days, or the test type or the priority is
 * not known. Mapped to HTTP 400; the field lets the client mark the input.
 */
public class InvalidMetricsFilterException extends DomainException {

    private static final long serialVersionUID = 1L;

    private final String field;

    /**
     * Creates the exception.
     *
     * @param field   name of the wrong field: {@code from}, {@code to}, {@code testTypeCode} or {@code priority}
     * @param message what is wrong
     */
    public InvalidMetricsFilterException(String field, String message) {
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
