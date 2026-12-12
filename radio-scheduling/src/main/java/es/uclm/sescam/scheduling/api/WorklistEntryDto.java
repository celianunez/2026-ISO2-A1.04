package es.uclm.sescam.scheduling.api;

import java.util.Optional;

/**
 * One appointment of the daily worklist (CU-14), with the professional assigned to it. The professional is not a
 * component of the frozen {@link AppointmentDto}, so it goes here (D-52).
 *
 * @param appointment    the appointment: time, room, test type, patient and status
 * @param professionalId user id of the professional assigned to it; empty until admissions assigns one (D-52)
 */
public record WorklistEntryDto(AppointmentDto appointment, Optional<String> professionalId) {
}
