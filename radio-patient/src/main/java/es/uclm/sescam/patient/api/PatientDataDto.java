package es.uclm.sescam.patient.api;

import java.time.LocalDate;

/**
 * Demographic and contact data of a patient that admissions enters or confirms (everything except the identifier
 * and the active flag). Also the HCE data offered to prefill the registration form.
 *
 * @param name      full name; mandatory
 * @param birthDate date of birth; mandatory, not in the future
 * @param sex       administrative sex; {@link Sex#UNKNOWN} if not known
 * @param address   postal address; empty if none
 * @param phone     phone number; empty if none
 */
public record PatientDataDto(String name, LocalDate birthDate, Sex sex, String address, String phone) {
}
