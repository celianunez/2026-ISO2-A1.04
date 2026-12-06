package es.uclm.sescam.pacsadapter.api;

import es.uclm.sescam.common.api.DomainException;

/**
 * Thrown when the RIS/PACS cannot be reached, does not answer in time or gives an invalid answer (or the simulator is
 * in one of those failure modes). The caller records nothing extra: the adapter keeps the failure for the status page,
 * and CU-25 turns it into a "PACS unavailable" result (D-08).
 */
public class PacsUnavailableException extends DomainException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     *
     * @param message what failed, for the log and the status page (never patient data)
     */
    public PacsUnavailableException(String message) {
        super(message);
    }
}
