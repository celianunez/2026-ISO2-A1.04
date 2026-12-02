package es.uclm.sescam.scheduling.api;

import java.time.LocalDateTime;

/**
 * A time slot of a room, as a half-open interval {@code [startsAt, endsAt)} in the time zone of the hospital.
 *
 * @param roomCode room code (CU-17, CU-23)
 * @param startsAt start of the slot (inclusive)
 * @param endsAt   end of the slot (exclusive): {@code startsAt} plus the duration of the test type
 */
public record SlotDto(String roomCode, LocalDateTime startsAt, LocalDateTime endsAt) {
}
