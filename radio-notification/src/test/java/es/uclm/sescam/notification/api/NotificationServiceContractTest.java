package es.uclm.sescam.notification.api;

import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.catalogue.api.ICatalogueService;
import es.uclm.sescam.catalogue.api.Modality;
import es.uclm.sescam.catalogue.api.TestTypeDto;
import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.configuration.api.IConfigurationService;
import es.uclm.sescam.notification.MutableClock;
import es.uclm.sescam.notification.application.ChannelUnavailableException;
import es.uclm.sescam.notification.application.NotificationChannel;
import es.uclm.sescam.notification.application.NotificationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

/**
 * Contract test of {@link INotificationService} against the real store (H2): it behaves as its Javadoc says (test cases
 * C1–C6 of #142). The modules it calls (configuration, catalogue, audit) and the channel are mocked.
 *
 * <p>The test is not transactional: each operation commits on its own, as in production, so C5 can check that a
 * rolled-back caller leaves nothing behind (D-43).
 */
@DataJpaTest
@Import({NotificationService.class, NotificationServiceContractTest.ClockConfig.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class NotificationServiceContractTest {

    private static final String P001 = "DEMO-PATIENT-001";
    private static final LocalDateTime START = LocalDateTime.of(2026, 12, 5, 10, 0);
    private static final LocalDateTime DUE = LocalDateTime.of(2026, 12, 4, 10, 0);

    @Autowired
    private INotificationService notifications;

    @Autowired
    private MutableClock clock;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PlatformTransactionManager txManager;

    @MockitoBean
    private IConfigurationService configuration;

    @MockitoBean
    private ICatalogueService catalogue;

    @MockitoBean
    private IAuditService audit;

    @MockitoBean
    private NotificationChannel channel;

    /** Test cleanup only: the module never deletes messages or reminders. */
    @BeforeEach
    void cleanTheStoreAndLogInAsTheFirstPatient() {
        jdbc.update("delete from notification");
        jdbc.update("delete from reminder");
        clock.set(LocalDateTime.of(2026, 12, 4, 9, 0));
        when(configuration.getReminderLeadTime()).thenReturn(Duration.ofHours(24));
        when(catalogue.findTestType("CT-HEAD")).thenReturn(Optional.of(new TestTypeDto("CT-HEAD", "Head CT",
                Modality.CT, "CT-1", 25, "", false, false, "", false, true)));
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                P001, "n/a", List.of(new SimpleGrantedAuthority(Role.PATIENT.authority()))));
    }

    @AfterEach
    void clearTheSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("C1 · a notified message is in the inbox")
    void notifyThenInbox() {
        notifications.notify(P001, NotificationType.APPOINTMENT_BOOKED, "Your Head CT is booked");

        assertThat(notifications.getInbox(P001)).singleElement().satisfies(message -> {
            assertThat(message.id()).isPositive();
            assertThat(message.type()).isEqualTo(NotificationType.APPOINTMENT_BOOKED);
            assertThat(message.text()).isEqualTo("Your Head CT is booked");
            assertThat(message.createdAt()).isEqualTo(clock.instant());
        });
    }

    @Test
    @DisplayName("C2 · a scheduled reminder reaches the inbox at its due time")
    void scheduledReminderReachesTheInbox() {
        notifications.scheduleReminder(1, P001, "CT-HEAD", START);
        clock.set(DUE);

        assertThat(notifications.sendDueReminders()).isEqualTo(1);

        assertThat(notifications.getInbox(P001)).singleElement()
                .extracting(NotificationDto::type).isEqualTo(NotificationType.APPOINTMENT_REMINDER);
    }

    @Test
    @DisplayName("C3 · a second scheduleReminder replaces the first: one reminder, at the new time")
    void secondScheduleReplacesTheFirst() {
        notifications.scheduleReminder(1, P001, "CT-HEAD", START);
        notifications.scheduleReminder(1, P001, "CT-HEAD", LocalDateTime.of(2026, 12, 6, 12, 0));

        clock.set(DUE);
        assertThat(notifications.sendDueReminders()).isZero();
        clock.set(LocalDateTime.of(2026, 12, 5, 12, 0));
        assertThat(notifications.sendDueReminders()).isEqualTo(1);

        assertThat(notifications.getInbox(P001)).singleElement()
                .extracting(NotificationDto::text).asString().contains("06/12/2026 at 12:00");
        assertThat(jdbc.queryForObject("select count(*) from reminder", Long.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("C4 · a cancelled reminder is never sent")
    void cancelledReminderIsNotSent() {
        notifications.scheduleReminder(1, P001, "CT-HEAD", START);
        notifications.cancelReminder(1);
        clock.set(DUE);

        assertThat(notifications.sendDueReminders()).isZero();

        assertThat(notifications.getInbox(P001)).isEmpty();
    }

    @Test
    @DisplayName("C5 · D-43 · a message notified in a transaction that rolls back is not stored")
    void rolledBackCallerLeavesNothing() {
        new TransactionTemplate(txManager).executeWithoutResult(status -> {
            notifications.notify(P001, NotificationType.APPOINTMENT_BOOKED, "booking that fails");
            notifications.scheduleReminder(1, P001, "CT-HEAD", START);
            status.setRollbackOnly();
        });

        assertThat(notifications.getInbox(P001)).isEmpty();
        assertThat(jdbc.queryForObject("select count(*) from reminder", Long.class)).isZero();
    }

    @Test
    @DisplayName("C6 · sendDueReminders never throws because the channel is down")
    void channelDownDoesNotThrow() {
        doThrow(new ChannelUnavailableException("down")).when(channel).send(anyString(), anyString());
        notifications.notify(P001, NotificationType.APPOINTMENT_BOOKED, "Your Head CT is booked");

        assertThatCode(() -> assertThat(notifications.sendDueReminders()).isZero()).doesNotThrowAnyException();

        assertThat(notifications.getInbox(P001)).hasSize(1);
    }

    /** The clock of the hospital, moved by each test. */
    @TestConfiguration
    static class ClockConfig {

        @Bean
        MutableClock clock() {
            return new MutableClock(LocalDateTime.of(2026, 12, 4, 9, 0));
        }
    }
}
