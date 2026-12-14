package es.uclm.sescam.metrics.api;

import java.util.OptionalDouble;

/**
 * Occupancy of one room or equipment in the period (CU-16): booked time over opening time (CU-17).
 *
 * @param roomCode            code of the room or equipment
 * @param bookedMinutes       minutes of the appointments booked in it, cancelled ones excluded
 * @param openMinutes         minutes it was open in the period
 * @param occupancyPercentage {@code bookedMinutes} over {@code openMinutes}, from 0 to 100; empty when it was never
 *                            open
 */
public record RoomOccupancyDto(String roomCode, long bookedMinutes, long openMinutes,
                               OptionalDouble occupancyPercentage) {
}
