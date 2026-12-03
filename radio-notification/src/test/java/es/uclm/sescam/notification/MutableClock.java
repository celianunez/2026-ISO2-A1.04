package es.uclm.sescam.notification;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

/** A clock of the hospital (Europe/Madrid) that a test moves by hand, to reach the due time of a reminder. */
public final class MutableClock extends Clock {

    /** Time zone of the hospital. */
    public static final ZoneId MADRID = ZoneId.of("Europe/Madrid");

    private Instant now;

    /**
     * Creates the clock at a local time of the hospital.
     *
     * @param localTime the starting time
     */
    public MutableClock(LocalDateTime localTime) {
        set(localTime);
    }

    /**
     * Moves the clock to a local time of the hospital.
     *
     * @param localTime the new time
     */
    public void set(LocalDateTime localTime) {
        this.now = localTime.atZone(MADRID).toInstant();
    }

    @Override
    public ZoneId getZone() {
        return MADRID;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        throw new UnsupportedOperationException("The test clock is always in the zone of the hospital");
    }

    @Override
    public Instant instant() {
        return now;
    }
}
