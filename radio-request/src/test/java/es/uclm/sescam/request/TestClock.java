package es.uclm.sescam.request;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

/**
 * A clock of the hospital time zone that stays still until a test moves it, so the timer of CU-07 can be run on chosen
 * days. {@link RequestTestSupport} puts it back to {@link RequestTestApplication#NOW} before each test.
 */
public final class TestClock extends Clock {

    private static final ZoneId HOSPITAL = ZoneId.of("Europe/Madrid");

    private volatile Instant now;

    TestClock(Instant now) {
        this.now = now;
    }

    void set(Instant instant) {
        now = instant;
    }

    @Override
    public ZoneId getZone() {
        return HOSPITAL;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return Clock.fixed(now, zone);
    }

    @Override
    public Instant instant() {
        return now;
    }
}
