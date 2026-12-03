package es.uclm.sescam.notification.domain;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Template of the reminder text (HU-02-T1), for example
 * {@code Reminder: Head CT on 05/12/2026 at 10:00, room CT-1. Preparation: Fasting 6 hours}.
 *
 * <p>The preparation sentence appears only when the test type has instructions (A2); the room only when it is known.
 * Only the test type and the time are shown: no clinical details (D-10).
 */
public final class ReminderText {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private ReminderText() {
    }

    /**
     * Builds the text of a reminder.
     *
     * @param testName                name of the test type (or its code if it is not in the catalogue)
     * @param room                    room of the test type; omitted if blank
     * @param startsAt                start of the appointment
     * @param preparationInstructions preparation of the test type; omitted if blank
     * @return the text to store in the inbox
     */
    public static String build(String testName, String room, LocalDateTime startsAt, String preparationInstructions) {
        StringBuilder text = new StringBuilder("Reminder: ")
                .append(testName)
                .append(" on ").append(DATE.format(startsAt))
                .append(" at ").append(TIME.format(startsAt));
        if (room != null && !room.isBlank()) {
            text.append(", room ").append(room.strip());
        }
        text.append('.');
        if (preparationInstructions != null && !preparationInstructions.isBlank()) {
            text.append(" Preparation: ").append(preparationInstructions.strip());
        }
        return text.toString();
    }
}
