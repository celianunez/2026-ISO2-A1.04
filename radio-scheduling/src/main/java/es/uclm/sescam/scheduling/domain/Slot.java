package es.uclm.sescam.scheduling.domain;

import java.time.LocalDateTime;
import java.util.Objects;

/** A room and a half-open interval in the hospital's local time. */
public record Slot(String roomCode, LocalDateTime startsAt, LocalDateTime endsAt) {

    public Slot {
        if (roomCode == null || roomCode.isBlank()) {
            throw new IllegalArgumentException("A room code is required");
        }
        Objects.requireNonNull(startsAt, "Start time is required");
        Objects.requireNonNull(endsAt, "End time is required");
        if (!startsAt.isBefore(endsAt)) {
            throw new IllegalArgumentException("The end time must be after the start time");
        }
    }

    /** Returns whether both slots occupy the same room at the same time. */
    public boolean overlaps(Slot other) {
        return roomCode.equals(other.roomCode())
                && startsAt.isBefore(other.endsAt())
                && other.startsAt().isBefore(endsAt);
    }
}
