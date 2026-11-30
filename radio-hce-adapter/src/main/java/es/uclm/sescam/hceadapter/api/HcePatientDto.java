package es.uclm.sescam.hceadapter.api;

import java.time.LocalDate;

/**
 * A patient as known by HCE / admission (FHIR {@code Patient}-like fields). Fictitious data only.
 *
 * @param identifier patient identifier (health card number)
 * @param name       full name
 * @param birthDate  date of birth
 * @param sex        administrative sex as a FHIR code: {@code female}, {@code male}, {@code other} or {@code unknown}
 * @param address    postal address; empty if HCE has none
 * @param phone      phone number; empty if HCE has none
 */
public record HcePatientDto(
        String identifier,
        String name,
        LocalDate birthDate,
        String sex,
        String address,
        String phone) {
}
