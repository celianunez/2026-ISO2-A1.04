package es.uclm.sescam.patient.api;

import java.time.LocalDate;

/**
 * A local patient, as returned by {@link IPatientService}. Fictitious data only.
 *
 * @param identifier patient identifier (health card number), unique
 * @param name       full name
 * @param birthDate  date of birth
 * @param sex        administrative sex
 * @param address    postal address; empty if none
 * @param phone      phone number; empty if none
 * @param active     {@code false} once the patient has been deactivated
 */
public record PatientDto(
        String identifier,
        String name,
        LocalDate birthDate,
        Sex sex,
        String address,
        String phone,
        boolean active) {
}
