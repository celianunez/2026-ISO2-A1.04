package es.uclm.sescam.hceadapter.api;

import java.util.Optional;

/**
 * Gateway to the HCE / admission system of the hospital (CU-21, D-08).
 *
 * <p>The real system would be reached with FHIR or HL7; in this project it is simulated. The simulator has fictitious
 * patients and a failure mode in which {@link #findPatient(String)} throws {@link HceUnavailableException}.
 *
 * <p>An integration failure must never block the rest of the system (D-08): the caller catches
 * {@link HceUnavailableException}, records the failure in the audit log (the adapter does not depend on
 * {@code radio-audit}) and lets the user go on, for example with a manual registration (CU-12). The adapter keeps the
 * latest failures so that the integration status page (CU-21) can show them.
 */
public interface IHceGateway {

    /**
     * Looks for a patient in HCE / admission by their identifier.
     *
     * @param identifier patient identifier (health card number); must not be null or blank
     * @return the patient as known by HCE, or empty if HCE has no patient with that identifier
     * @throws HceUnavailableException if HCE / admission cannot be reached
     */
    Optional<HcePatientDto> findPatient(String identifier);

    /**
     * Returns the state of the integration, for the status page of CU-21. Never fails: it reports the last known
     * state.
     *
     * @return whether HCE answered the last call, and the latest failures
     */
    HceStatusDto getStatus();
}
