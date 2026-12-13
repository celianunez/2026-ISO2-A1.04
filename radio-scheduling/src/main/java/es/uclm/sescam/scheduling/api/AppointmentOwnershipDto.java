package es.uclm.sescam.scheduling.api;

/**
 * Who an appointment belongs to, without any clinical data (D-69, as D-67 for the requests).
 *
 * <p>It is what {@link ISchedulingService#findAppointmentOwnership(long)} returns: the identifier of the appointment,
 * the patient that owns it and its status, never the test type, the room or the slot. A module that checks who an
 * appointment belongs to uses it before reading the appointment, so a denied access leaves no successful read of
 * another patient's appointment in the audit log (D-10).
 *
 * @param id         identifier of the appointment
 * @param patientId  health card number of the patient that owns it (D-44)
 * @param status     state of the appointment, also {@link AppointmentStatus#CANCELLED}
 */
public record AppointmentOwnershipDto(long id, String patientId, AppointmentStatus status) {
}
