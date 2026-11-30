package es.uclm.sescam.patient.api;

import java.util.Optional;

/**
 * Result of {@link IPatientService#lookUp(String)}. JSON:
 * {@code { "outcome": "...", "patient": { ... } | null, "prefill": { ... } | null }}.
 *
 * @param outcome what the lookup found
 * @param patient the stored patient; present only when the outcome is {@link LookupOutcome#LOCAL_MATCH}
 * @param prefill the HCE data to prefill the registration form; present only when the outcome is
 *                {@link LookupOutcome#HCE_MATCH}
 */
public record PatientLookupDto(LookupOutcome outcome, Optional<PatientDto> patient, Optional<PatientDataDto> prefill) {
}
