package es.uclm.sescam.notification.domain;

import es.uclm.sescam.common.api.DomainException;
import es.uclm.sescam.notification.api.NotificationDto;
import es.uclm.sescam.notification.api.NotificationType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** A message of the inbox and its delivery state (test case D8 of #142). */
class NotificationTest {

    private static final Instant T0 = Instant.parse("2026-12-04T08:00:00Z");
    private static final Instant T1 = Instant.parse("2026-12-04T08:01:00Z");

    @Test
    @DisplayName("a new message is pending delivery, with no attempts")
    void aNewMessageIsPending() {
        Notification message = Notification.create("DEMO-PATIENT-001", NotificationType.APPOINTMENT_BOOKED,
                " Your appointment is booked ", T0);

        assertThat(message.getPatientId()).isEqualTo("DEMO-PATIENT-001");
        assertThat(message.getType()).isEqualTo(NotificationType.APPOINTMENT_BOOKED);
        assertThat(message.getText()).isEqualTo("Your appointment is booked");
        assertThat(message.getCreatedAt()).isEqualTo(T0);
        assertThat(message.getDelivery()).isEqualTo(DeliveryStatus.PENDING);
        assertThat(message.getAttempts()).isZero();
        assertThat(message.getSentAt()).isNull();
    }

    @Test
    @DisplayName("D8 · a failed attempt keeps it pending; then a delivery marks it sent")
    void failedAttemptThenSent() {
        Notification message = Notification.create("DEMO-PATIENT-001", NotificationType.APPOINTMENT_REMINDER, "x", T0);

        message.markFailedAttempt();
        assertThat(message.getDelivery()).isEqualTo(DeliveryStatus.PENDING);
        assertThat(message.getAttempts()).isEqualTo(1);

        message.markSent(T1);
        assertThat(message.getDelivery()).isEqualTo(DeliveryStatus.SENT);
        assertThat(message.getSentAt()).isEqualTo(T1);
    }

    @Test
    @DisplayName("the public view has the identifier, type, text and creation time")
    void toDto() {
        Notification message = Notification.create("DEMO-PATIENT-001", NotificationType.APPOINTMENT_CANCELLED, "x", T0);
        ReflectionTestUtils.setField(message, "id", 7L); // as the store assigns it

        assertThat(message.toDto()).isEqualTo(new NotificationDto(7, NotificationType.APPOINTMENT_CANCELLED, "x", T0));
    }

    @Test
    @DisplayName("a missing or too long value is rejected")
    void invalidValuesAreRejected() {
        assertThatThrownBy(() -> Notification.create(" ", NotificationType.APPOINTMENT_BOOKED, "x", T0))
                .isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> Notification.create("DEMO-PATIENT-001", null, "x", T0))
                .isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> Notification.create("DEMO-PATIENT-001", NotificationType.APPOINTMENT_BOOKED, null, T0))
                .isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> Notification.create("DEMO-PATIENT-001", NotificationType.APPOINTMENT_BOOKED,
                "x".repeat(Notification.MAX_TEXT_LENGTH + 1), T0))
                .isInstanceOf(DomainException.class);
    }
}
