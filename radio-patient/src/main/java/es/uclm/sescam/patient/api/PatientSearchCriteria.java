package es.uclm.sescam.patient.api;

/**
 * What to look for in {@link IPatientService#search(PatientSearchCriteria)}.
 *
 * @param text            start of the identifier or part of the name, ignoring case; blank or {@code null} for every
 *                        patient
 * @param includeInactive {@code true} to include deactivated patients
 */
public record PatientSearchCriteria(String text, boolean includeInactive) {
}
