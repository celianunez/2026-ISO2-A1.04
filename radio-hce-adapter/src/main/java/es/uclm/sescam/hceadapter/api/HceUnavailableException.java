package es.uclm.sescam.hceadapter.api;

import es.uclm.sescam.common.api.DomainException;

/**
 * Thrown when HCE / admission cannot be reached (or the simulator is in failure mode). The caller records the failure
 * and lets the user go on without HCE (D-08).
 */
public class HceUnavailableException extends DomainException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     *
     * @param message what failed, for the log and the audit entry (never patient data)
     */
    public HceUnavailableException(String message) {
        super(message);
    }
}
