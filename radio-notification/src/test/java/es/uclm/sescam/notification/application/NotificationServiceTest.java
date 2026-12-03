package es.uclm.sescam.notification.application;

import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.catalogue.api.ICatalogueService;
import es.uclm.sescam.catalogue.api.Modality;
import es.uclm.sescam.catalogue.api.TestTypeDto;
import es.uclm.sescam.common.api.DomainException;
import es.uclm.sescam.common.api.ForbiddenOperationException;
import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.common.api.UserRef;
import es.uclm.sescam.configuration.api.IConfigurationService;
import es.uclm.sescam.notification.MutableClock;
import es.uclm.sescam.notification.api.NotificationDto;
import es.uclm.sescam.notification.api.NotificationType;
import es.uclm.sescam.notification.domain.DeliveryStatus;
import es.uclm.sescam.notification.domain.Notification;
import es.uclm.sescam.notification.domain.Reminder;
import es.uclm.sescam.notification.domain.ReminderStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Behaviour of {@link NotificationService} for every flow of CU-02 (test cases S1–S20 of #142), with a clock of the
 * hospital moved by hand and the collaborators of other modules mocked.
 *
 * <p>Common data: lead time 24 h; appointment 1 is a {@code CT-HEAD} on 05/12/2026 at 10:00, so its reminder is due on
 * 04/12/2026 at 10:00.
 */
class NotificationServiceTest {

    private static final String P001 = "DEMO-PATIENT-001";
    private static final String P002 = "DEMO-PATIENT-002";
    private static final LocalDateTime START = LocalDateTime.of(2026, 12, 5, 10, 0);
    private static final LocalDateTime DUE = LocalDateTime.of(2026, 12, 4, 10, 0);

    private final InMemoryStores.Notifications notifications = new InMemoryStores.Notifications();
    private final InMemoryStores.Reminders reminders = new InMemoryStores.Reminders();
    private final IConfigurationService configuration = mock(IConfigurationService.class);
    private final ICatalogueService catalogue = mock(ICatalogueService.class);
    private final IAuditService audit = mock(IAuditService.class);
    private final NotificationChannel channel = mock(NotificationChannel.class);
    private final MutableClock clock = new MutableClock(LocalDateTime.of(2026, 12, 4, 9, 0));

    private NotificationService service;

    @BeforeEach
    void createTheService() {
        when(configuration.getReminderLeadTime()).thenReturn(Duration.ofHours(24));
        when(catalogue.findTestType("CT-HEAD")).thenReturn(Optional.of(headCt("")));
        service = new NotificationService(notifications, reminders, configuration, catalogue, audit, channel, clock);
    }

    @AfterEach
    void clearTheSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    // --- notify -------------------------------------------------------------------------------------------------

    @Test
    @DisplayName("S1 · notify stores the message in the inbox, pending delivery")
    void notifyStoresAMessage() {
        service.notify(P001, NotificationType.APPOINTMENT_BOOKED, "Your Head CT is booked");

        assertThat(notifications.all()).singleElement().satisfies(message -> {
            assertThat(message.getPatientId()).isEqualTo(P001);
            assertThat(message.getType()).isEqualTo(NotificationType.APPOINTMENT_BOOKED);
            assertThat(message.getText()).isEqualTo("Your Head CT is booked");
            assertThat(message.getCreatedAt()).isEqualTo(clock.instant());
            assertThat(message.getDelivery()).isEqualTo(DeliveryStatus.PENDING);
        });
    }

    @Test
    @DisplayName("S2 · invalid data is rejected and nothing is stored")
    void notifyRejectsInvalidData() {
        assertThatThrownBy(() -> service.notify(" ", NotificationType.APPOINTMENT_BOOKED, "x"))
                .isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> service.notify(P001, null, "x"))
                .isInstanceOf(DomainException.class);

        assertThat(notifications.all()).isEmpty();
    }

    // --- scheduleReminder / cancelReminder ----------------------------------------------------------------------

    @Test
    @DisplayName("S3 · scheduleReminder stores a reminder due at the start minus the configured lead time")
    void scheduleReminderUsesTheLeadTime() {
        service.scheduleReminder(1, P001, "CT-HEAD", START);

        assertThat(reminders.all()).singleElement().satisfies(reminder -> {
            assertThat(reminder.getDueAt()).isEqualTo(DUE);
            assertThat(reminder.getStatus()).isEqualTo(ReminderStatus.PENDING);
        });
        verify(configuration).getReminderLeadTime();
    }

    @Test
    @DisplayName("S4 · A1 · scheduling again for the same appointment replaces the reminder (reschedule)")
    void scheduleReminderAgainReplacesIt() {
        service.scheduleReminder(1, P001, "CT-HEAD", START);

        service.scheduleReminder(1, P001, "CT-HEAD", LocalDateTime.of(2026, 12, 6, 12, 0));

        assertThat(reminders.all()).singleElement()
                .extracting(Reminder::getDueAt).isEqualTo(LocalDateTime.of(2026, 12, 5, 12, 0));
    }

    @Test
    @DisplayName("S5 · A1 · cancelReminder cancels the pending reminder")
    void cancelReminderCancelsIt() {
        service.scheduleReminder(1, P001, "CT-HEAD", START);

        service.cancelReminder(1);

        assertThat(reminders.all()).singleElement()
                .extracting(Reminder::getStatus).isEqualTo(ReminderStatus.CANCELLED);
    }

    @Test
    @DisplayName("S6 · cancelling an appointment with no pending reminder does nothing")
    void cancelReminderWithoutReminderDoesNothing() {
        service.cancelReminder(99);

        assertThat(reminders.all()).isEmpty();
        assertThat(reminders.saves()).isZero();
    }

    // --- sendDueReminders ---------------------------------------------------------------------------------------

    @Test
    @DisplayName("S7 · at the due time the reminder is written to the inbox and delivered once")
    void aDueReminderIsSent() {
        service.scheduleReminder(1, P001, "CT-HEAD", START);
        clock.set(DUE);

        int delivered = service.sendDueReminders();

        assertThat(delivered).isEqualTo(1);
        assertThat(reminders.all()).singleElement()
                .extracting(Reminder::getStatus).isEqualTo(ReminderStatus.SENT);
        assertThat(notifications.all()).singleElement().satisfies(message -> {
            assertThat(message.getPatientId()).isEqualTo(P001);
            assertThat(message.getType()).isEqualTo(NotificationType.APPOINTMENT_REMINDER);
            assertThat(message.getText()).isEqualTo("Reminder: Head CT on 05/12/2026 at 10:00, room CT-1.");
            assertThat(message.getDelivery()).isEqualTo(DeliveryStatus.SENT);
        });
        verify(channel, times(1)).send(P001, "Reminder: Head CT on 05/12/2026 at 10:00, room CT-1.");
    }

    @Test
    @DisplayName("S8 · A2 · the reminder includes the preparation of the test type")
    void theReminderIncludesThePreparation() {
        when(catalogue.findTestType("CT-HEAD")).thenReturn(Optional.of(headCt("Fasting 6 hours")));
        service.scheduleReminder(1, P001, "CT-HEAD", START);
        clock.set(DUE);

        service.sendDueReminders();

        assertThat(notifications.all()).singleElement()
                .extracting(Notification::getText).asString().contains("Preparation: Fasting 6 hours");
    }

    @Test
    @DisplayName("S9 · A3 · one minute before the due time nothing is sent")
    void nothingIsDue() {
        service.scheduleReminder(1, P001, "CT-HEAD", START);
        clock.set(DUE.minusMinutes(1));

        int delivered = service.sendDueReminders();

        assertThat(delivered).isZero();
        assertThat(notifications.all()).isEmpty();
        verifyNoInteractions(channel);
    }

    @Test
    @DisplayName("S10 · A1 · a cancelled reminder is not sent when its old time is reached")
    void aCancelledReminderIsNotSent() {
        service.scheduleReminder(1, P001, "CT-HEAD", START);
        service.cancelReminder(1);
        clock.set(DUE);

        int delivered = service.sendDueReminders();

        assertThat(delivered).isZero();
        assertThat(notifications.all()).isEmpty();
        verifyNoInteractions(channel);
    }

    @Test
    @DisplayName("S11 · late booking: a reminder already past its due time is sent on the next run")
    void aLateBookingIsSentOnTheNextRun() {
        clock.set(DUE);
        service.scheduleReminder(2, P001, "CT-HEAD", LocalDateTime.of(2026, 12, 4, 20, 0));

        int delivered = service.sendDueReminders();

        assertThat(delivered).isEqualTo(1);
        assertThat(reminders.findByAppointmentId(2)).get()
                .extracting(Reminder::getStatus).isEqualTo(ReminderStatus.SENT);
    }

    @Test
    @DisplayName("S12 · if the appointment has already started, the reminder expires and is not sent")
    void aReminderOfAStartedAppointmentExpires() {
        service.scheduleReminder(1, P001, "CT-HEAD", START);
        clock.set(LocalDateTime.of(2026, 12, 5, 10, 30));

        int delivered = service.sendDueReminders();

        assertThat(delivered).isZero();
        assertThat(reminders.all()).singleElement()
                .extracting(Reminder::getStatus).isEqualTo(ReminderStatus.EXPIRED);
        assertThat(notifications.all()).isEmpty();
    }

    @Test
    @DisplayName("S13 · E1 · if the channel fails, the message stays in the inbox, pending, and nothing is thrown")
    void aChannelFailureKeepsTheMessagePending() {
        doThrow(new ChannelUnavailableException("down")).when(channel).send(anyString(), anyString());
        service.notify(P001, NotificationType.APPOINTMENT_BOOKED, "Your Head CT is booked");

        int delivered = service.sendDueReminders();

        assertThat(delivered).isZero();
        assertThat(notifications.all()).singleElement().satisfies(message -> {
            assertThat(message.getDelivery()).isEqualTo(DeliveryStatus.PENDING);
            assertThat(message.getAttempts()).isEqualTo(1);
        });
    }

    @Test
    @DisplayName("S14 · E1 · the next run delivers the pending message once the channel works")
    void theNextRunRetries() {
        doThrow(new ChannelUnavailableException("down")).doNothing().when(channel).send(anyString(), anyString());
        service.notify(P001, NotificationType.APPOINTMENT_BOOKED, "Your Head CT is booked");
        service.sendDueReminders();

        int delivered = service.sendDueReminders();

        assertThat(delivered).isEqualTo(1);
        assertThat(notifications.all()).singleElement()
                .extracting(Notification::getDelivery).isEqualTo(DeliveryStatus.SENT);
    }

    @Test
    @DisplayName("S15 · E1 · one failed delivery does not stop the others")
    void oneFailureDoesNotStopTheOthers() {
        doThrow(new ChannelUnavailableException("down")).when(channel).send(eq(P001), anyString());
        doNothing().when(channel).send(eq(P002), anyString());
        service.notify(P001, NotificationType.APPOINTMENT_BOOKED, "first");
        service.notify(P002, NotificationType.APPOINTMENT_BOOKED, "second");

        int delivered = service.sendDueReminders();

        assertThat(delivered).isEqualTo(1);
        assertThat(notifications.all()).extracting(Notification::getDelivery)
                .containsExactly(DeliveryStatus.PENDING, DeliveryStatus.SENT);
    }

    @Test
    @DisplayName("S16 · a reminder is sent only once")
    void aReminderIsSentOnlyOnce() {
        service.scheduleReminder(1, P001, "CT-HEAD", START);
        clock.set(DUE);
        service.sendDueReminders();

        clock.set(DUE.plusMinutes(1));
        int secondRun = service.sendDueReminders();

        assertThat(secondRun).isZero();
        assertThat(notifications.all()).hasSize(1);
        verify(channel, times(1)).send(anyString(), anyString());
    }

    @Test
    @DisplayName("S17 · a test type missing from the catalogue: sent with its code and no preparation")
    void aMissingTestTypeIsSentWithoutPreparation() {
        when(catalogue.findTestType("XX-GONE")).thenReturn(Optional.empty());
        service.scheduleReminder(3, P001, "XX-GONE", START);
        clock.set(DUE);

        service.sendDueReminders();

        assertThat(notifications.all()).singleElement()
                .extracting(Notification::getText).isEqualTo("Reminder: XX-GONE on 05/12/2026 at 10:00.");
    }

    // --- getInbox -----------------------------------------------------------------------------------------------

    @Test
    @DisplayName("S18 · a patient sees only their own messages, newest first, and the read is audited")
    void aPatientReadsTheirOwnInbox() {
        service.notify(P001, NotificationType.APPOINTMENT_BOOKED, "old");
        clock.set(LocalDateTime.of(2026, 12, 4, 9, 5));
        service.notify(P002, NotificationType.APPOINTMENT_BOOKED, "of another patient");
        clock.set(LocalDateTime.of(2026, 12, 4, 9, 10));
        service.notify(P001, NotificationType.APPOINTMENT_RESCHEDULED, "new");
        logInAs(P001, Role.PATIENT);

        List<NotificationDto> inbox = service.getInbox(P001);

        assertThat(inbox).extracting(NotificationDto::text).containsExactly("new", "old");
        verify(audit).record(new UserRef(P001, P001, Role.PATIENT), "READ", "patient/DEMO-PATIENT-001/notifications");
    }

    @Test
    @DisplayName("S19 · E2 · a patient cannot read the inbox of another patient")
    void aPatientCannotReadAnotherInbox() {
        service.notify(P002, NotificationType.APPOINTMENT_BOOKED, "of another patient");
        logInAs(P001, Role.PATIENT);

        assertThatThrownBy(() -> service.getInbox(P002)).isInstanceOf(ForbiddenOperationException.class);

        assertThat(notifications.inboxQueries()).isZero();
        verifyNoInteractions(audit);
    }

    @Test
    @DisplayName("S19 · E3 · a user who is not a patient cannot read an inbox, even with the same identifier")
    void aNonPatientCannotReadAnInbox() {
        logInAs(P001, Role.PHYSICIAN);

        assertThatThrownBy(() -> service.getInbox(P001)).isInstanceOf(ForbiddenOperationException.class);

        verifyNoInteractions(audit);
    }

    @Test
    @DisplayName("S19 · without an authenticated user the inbox is denied")
    void anAnonymousCallerCannotReadAnInbox() {
        assertThatThrownBy(() -> service.getInbox(P001)).isInstanceOf(ForbiddenOperationException.class);
    }

    @Test
    @DisplayName("S20 · an empty inbox is an empty list")
    void anEmptyInbox() {
        logInAs(P001, Role.PATIENT);

        assertThat(service.getInbox(P001)).isEmpty();
        verify(channel, never()).send(anyString(), anyString());
    }

    private static void logInAs(String userId, Role role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                userId, "n/a", List.of(new SimpleGrantedAuthority(role.authority()))));
    }

    private static TestTypeDto headCt(String preparation) {
        return new TestTypeDto("CT-HEAD", "Head CT", Modality.CT, "CT-1", 25, preparation, false, false, "Pregnancy",
                false, true);
    }
}
