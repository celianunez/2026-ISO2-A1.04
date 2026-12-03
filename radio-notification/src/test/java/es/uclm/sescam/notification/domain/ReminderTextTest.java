package es.uclm.sescam.notification.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/** Template of the reminder text (test cases D6–D7 of #142). */
class ReminderTextTest {

    private static final LocalDateTime START = LocalDateTime.of(2026, 12, 5, 10, 0);

    @Test
    @DisplayName("D6 · the text has the test, date, time, room and preparation")
    void textWithPreparation() {
        String text = ReminderText.build("Head CT", "CT-1", START, "Fasting 6 hours");

        assertThat(text).isEqualTo("Reminder: Head CT on 05/12/2026 at 10:00, room CT-1. Preparation: Fasting 6 hours");
    }

    @Test
    @DisplayName("D7 · without preparation there is no preparation sentence")
    void textWithoutPreparation() {
        assertThat(ReminderText.build("Head CT", "CT-1", START, "")).doesNotContain("Preparation:");
        assertThat(ReminderText.build("Head CT", "CT-1", START, null)).doesNotContain("Preparation:");
    }

    @Test
    @DisplayName("without a room the room is left out")
    void textWithoutRoom() {
        assertThat(ReminderText.build("CT-HEAD", null, START, null))
                .isEqualTo("Reminder: CT-HEAD on 05/12/2026 at 10:00.");
        assertThat(ReminderText.build("CT-HEAD", " ", START, null)).doesNotContain("room");
    }
}
