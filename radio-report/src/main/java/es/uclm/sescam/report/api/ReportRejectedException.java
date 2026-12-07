package es.uclm.sescam.report.api;

import es.uclm.sescam.common.api.DomainException;

/**
 * Thrown when a draft cannot be saved or signed because of the state of the report or the request (E1 and E2 of
 * CU-09). Mapped to HTTP 400 with the reason. Nothing is saved: no version, no change of status and no notice.
 */
public class ReportRejectedException extends DomainException {

    private static final long serialVersionUID = 1L;

    /** Why the operation was rejected. */
    public enum Reason {
        /** The request is not {@code PERFORMED} or {@code REPORTED}. */
        REQUEST_NOT_PERFORMED,
        /** The report has no unsigned draft to sign. */
        NO_DRAFT,
        /** The draft id or its revision is not the current one: replaced by a later save, or already signed. */
        DRAFT_REPLACED,
        /** Both the findings and the conclusion of the draft are empty. */
        EMPTY_DRAFT
    }

    private final Reason reason;

    /**
     * Creates the exception.
     *
     * @param reason  why the operation was rejected
     * @param message what happened, for the client
     */
    public ReportRejectedException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    /**
     * Returns why the operation was rejected.
     *
     * @return the reason
     */
    public Reason reason() {
        return reason;
    }
}
