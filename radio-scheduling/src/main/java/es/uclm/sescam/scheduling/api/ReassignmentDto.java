package es.uclm.sescam.scheduling.api;

/**
 * Where admissions moves an appointment of the daily worklist (step 3 of CU-14). The time does not change. At least one
 * field is given; a {@code null} or blank field keeps what the appointment has.
 *
 * @param roomCode       another room or equipment compatible with the test type, free at that time
 * @param professionalId user id of the professional to assign (D-52)
 */
public record ReassignmentDto(String roomCode, String professionalId) {
}
