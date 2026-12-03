package es.uclm.sescam.notification.domain;

import es.uclm.sescam.common.api.DomainException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Rules of the reminder of an appointment (test cases D1–D5 of #142). */
class ReminderTest {

    private static final String P001 = "DEMO-PATIENT-001";
    private static final LocalDateTime START = LocalDateTime.of(2026, 12, 5, 10, 0);
    private static final Duration LEAD = Duration.ofHours(24);

    private static Reminder appointment1() {
        return Reminder.schedule(1, P001, "CT-HEAD", START, LEAD);
    }

    @Test
    @DisplayName("D1 · the reminder is due at the start minus the lead time, and pending")
    void dueAtTheStartMinusTheLeadTime() {
        Reminder reminder = appointment1();

        assertThat(reminder.getDueAt()).isEqualTo(LocalDateTime.of(2026, 12, 4, 10, 0));
        assertThat(reminder.getStatus()).isEqualTo(ReminderStatus.PENDING);
        assertThat(reminder.getAppointmentId()).isEqualTo(1);
        assertThat(reminder.getPatientId()).isEqualTo(P001);
        assertThat(reminder.getTestTypeCode()).isEqualTo("CT-HEAD");
    }

    @Test
    @DisplayName("D2 · due exactly at the lead time, not one minute before")
    void dueExactlyAtTheLeadTime() {
        Reminder reminder = appointment1();

        assertThat(reminder.isDue(LocalDateTime.of(2026, 12, 4, 9, 59))).isFalse();
        assertThat(reminder.isDue(LocalDateTime.of(2026, 12, 4, 10, 0))).isTrue();
    }

    @Test
    @DisplayName("D3 · replacing it (reschedule) moves the due time and keeps it pending")
    void replaceMovesTheDueTime() {
        Reminder reminder = appointment1();

        reminder.replace(P001, "CT-HEAD", LocalDateTime.of(2026, 12, 6, 12, 0), LEAD);

        assertThat(reminder.getDueAt()).isEqualTo(LocalDateTime.of(2026, 12, 5, 12, 0));
        assertThat(reminder.getStartsAt()).isEqualTo(LocalDateTime.of(2026, 12, 6, 12, 0));
        assertThat(reminder.getStatus()).isEqualTo(ReminderStatus.PENDING);
    }

    @Test
    @DisplayName("D3 · replacing a cancelled reminder makes it pending again (cancel, then book again)")
    void replaceAfterCancelIsPendingAgain() {
        Reminder reminder = appointment1();
        reminder.cancel();

        reminder.replace(P001, "CT-HEAD", LocalDateTime.of(2026, 12, 6, 12, 0), LEAD);

        assertThat(reminder.isPending()).isTrue();
    }

    @Test
    @DisplayName("D4 · a cancelled reminder is never due")
    void aCancelledReminderIsNeverDue() {
        Reminder reminder = appointment1();

        reminder.cancel();

        assertThat(reminder.getStatus()).isEqualTo(ReminderStatus.CANCELLED);
        assertThat(reminder.isDue(LocalDateTime.of(2026, 12, 4, 11, 0))).isFalse();
    }

    @Test
    @DisplayName("D5 · expired from the start of the appointment on")
    void expiredFromTheStart() {
        Reminder reminder = appointment1();

        assertThat(reminder.isExpired(LocalDateTime.of(2026, 12, 5, 9, 59))).isFalse();
        assertThat(reminder.isExpired(START)).isTrue();
    }

    @Test
    @DisplayName("markSent and markExpired only work on a pending reminder")
    void onlyAPendingReminderChangesState() {
        Reminder sent = appointment1();
        sent.markSent();
        Reminder expired = appointment1();
        expired.markExpired();

        assertThat(sent.getStatus()).isEqualTo(ReminderStatus.SENT);
        assertThat(expired.getStatus()).isEqualTo(ReminderStatus.EXPIRED);
        assertThat(sent.isExpired(START)).isFalse();
        assertThatThrownBy(sent::markSent).isInstanceOf(DomainException.class);
        assertThatThrownBy(expired::markExpired).isInstanceOf(DomainException.class);
    }

    @Test
    @DisplayName("invalid data is rejected")
    void invalidDataIsRejected() {
        assertThatThrownBy(() -> Reminder.schedule(1, " ", "CT-HEAD", START, LEAD))
                .isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> Reminder.schedule(1, P001, null, START, LEAD))
                .isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> Reminder.schedule(1, P001, "CT-HEAD", null, LEAD))
                .isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> Reminder.schedule(1, P001, "CT-HEAD", START, Duration.ofHours(-1)))
                .isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> Reminder.schedule(1, P001, "CT-HEAD", START, null))
                .isInstanceOf(DomainException.class);
    }
}
