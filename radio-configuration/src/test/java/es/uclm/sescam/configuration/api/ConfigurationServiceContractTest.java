package es.uclm.sescam.configuration.api;

import es.uclm.sescam.audit.api.AuditEntryDto;
import es.uclm.sescam.audit.api.AuditQuery;
import es.uclm.sescam.audit.api.AuditResult;
import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.common.api.NotFoundException;
import es.uclm.sescam.configuration.ConfigurationTestStore;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.transaction.TestTransaction;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalTime;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static es.uclm.sescam.configuration.ConfigurationTestStore.CLOCK;
import static es.uclm.sescam.configuration.ConfigurationTestStore.TODAY;
import static es.uclm.sescam.configuration.ConfigurationTestStore.countVersions;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DataJpaTest
@ContextConfiguration(classes = ConfigurationTestStore.class)
class ConfigurationServiceContractTest {

    private static final String USER = "configuration-contract-test";
    private static final String ROOM = "TEST-CONTRACT";
    private static final OpeningHoursDto MONDAY = hours(DayOfWeek.MONDAY, 8, 15);
    private static final OpeningHoursDto FRIDAY = hours(DayOfWeek.FRIDAY, 9, 14);
    private static final AppointmentPolicyDto POLICY = new AppointmentPolicyDto(24, 60, 12);
    private static final PriorityLevelDto URGENT = new PriorityLevelDto("URGENT", "Urgent", 1);
    private static final PriorityLevelDto ROUTINE = new PriorityLevelDto("ROUTINE", "Routine", 2);
    private static final Duration LEAD_TIME = Duration.ofHours(2);

    @Autowired
    private IConfigurationService configuration;

    @Autowired
    private IAuditService audit;

    @Autowired
    private JdbcTemplate database;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void returnsSchedulesInWeekdayOrderAndUsesTheInclusiveEffectiveDate() {
        authenticate("ADMINISTRATOR");
        var effectiveDate = TODAY.plusDays(3);
        configuration.updateRoomSchedule(ROOM, List.of(FRIDAY, MONDAY), TODAY);
        configuration.updateRoomSchedule(ROOM, List.of(FRIDAY), effectiveDate);

        assertTrue(configuration.getRoomSchedule(ROOM, TODAY.minusDays(1)).isEmpty());
        assertEquals(List.of(MONDAY, FRIDAY), configuration.getRoomSchedule(ROOM, effectiveDate.minusDays(1)));
        assertEquals(List.of(FRIDAY), configuration.getRoomSchedule(ROOM, effectiveDate));
    }

    @Test
    void anUnknownRoomIsNotFound() {
        assertThrows(NotFoundException.class, () -> configuration.getRoomSchedule("UNKNOWN", TODAY));
    }

    @Test
    void theUndatedGettersReturnValuesEffectiveToday() {
        authenticate("ADMINISTRATOR");
        configuration.updateAppointmentPolicy(POLICY, TODAY);
        configuration.updatePriorityLevels(List.of(ROUTINE, URGENT), TODAY);
        configuration.updateReminderLeadTime(LEAD_TIME, TODAY);

        var tomorrow = TODAY.plusDays(1);
        configuration.updateAppointmentPolicy(new AppointmentPolicyDto(48, 60, 12), tomorrow);
        configuration.updatePriorityLevels(List.of(ROUTINE), tomorrow);
        configuration.updateReminderLeadTime(Duration.ofHours(6), tomorrow);

        assertEquals(POLICY, configuration.getAppointmentPolicy());
        assertEquals(List.of(URGENT, ROUTINE), configuration.getPriorityLevels());
        assertEquals(LEAD_TIME, configuration.getReminderLeadTime());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidUpdates")
    void invalidUpdatesDoNotStoreOrAudit(String description, Consumer<IConfigurationService> update) {
        authenticate("ADMINISTRATOR");
        long versions = countVersions(database);

        assertThrows(InvalidParameterException.class, () -> update.accept(configuration));

        assertEquals(versions, countVersions(database));
        assertTrue(auditEntries().isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"PATIENT", "PHYSICIAN", "ADMISSIONS"})
    void everyUpdateRejectsNonAdministrators(String role) {
        authenticate(role);
        long versions = countVersions(database);

        assertThrows(AccessDeniedException.class, () -> configuration.updateRoomSchedule(ROOM, List.of(MONDAY), TODAY));
        assertThrows(AccessDeniedException.class, () -> configuration.updateAppointmentPolicy(POLICY, TODAY));
        assertThrows(AccessDeniedException.class, () -> configuration.updatePriorityLevels(List.of(URGENT), TODAY));
        assertThrows(AccessDeniedException.class, () -> configuration.updateReminderLeadTime(LEAD_TIME, TODAY));

        assertEquals(versions, countVersions(database));
        assertTrue(auditEntries().isEmpty());
    }

    @Test
    void aSuccessfulUpdateRecordsOneAuditEntryInTheSameTransaction() {
        authenticate("ADMINISTRATOR");
        long versions = countVersions(database);
        configuration.updateReminderLeadTime(LEAD_TIME, TODAY);
        assertEquals(LEAD_TIME, configuration.getReminderLeadTime());

        var entries = auditEntries();
        assertEquals(1, entries.size());
        var entry = entries.get(0);
        assertEquals(USER, entry.userId());
        assertEquals(CLOCK.instant(), entry.timestamp());
        assertEquals("UPDATE", entry.action());
        assertEquals("config/reminder-lead-time/PT2H@" + TODAY, entry.resource());
        assertEquals(AuditResult.SUCCESS, entry.result());

        TestTransaction.flagForRollback();
        TestTransaction.end();

        assertEquals(versions, countVersions(database));
        assertTrue(auditEntries().isEmpty());
    }

    private static Stream<Arguments> invalidUpdates() {
        var past = TODAY.minusDays(1);
        return Stream.of(
                invalid("closing time equals opening time",
                        c -> c.updateRoomSchedule(ROOM, List.of(hours(DayOfWeek.MONDAY, 8, 8)), TODAY)),
                invalid("closing time precedes opening time",
                        c -> c.updateRoomSchedule(ROOM, List.of(hours(DayOfWeek.MONDAY, 8, 7)), TODAY)),
                invalid("repeated weekday", c -> c.updateRoomSchedule(ROOM, List.of(MONDAY, MONDAY), TODAY)),
                invalid("past room schedule date", c -> c.updateRoomSchedule(ROOM, List.of(MONDAY), past)),
                invalid("negative minimum notice",
                        c -> c.updateAppointmentPolicy(new AppointmentPolicyDto(-1, 60, 12), TODAY)),
                invalid("negative maximum horizon",
                        c -> c.updateAppointmentPolicy(new AppointmentPolicyDto(24, -1, 12), TODAY)),
                invalid("negative cancellation deadline",
                        c -> c.updateAppointmentPolicy(new AppointmentPolicyDto(24, 60, -1), TODAY)),
                invalid("minimum notice exceeds the maximum horizon",
                        c -> c.updateAppointmentPolicy(new AppointmentPolicyDto(25, 1, 12), TODAY)),
                invalid("past policy date", c -> c.updateAppointmentPolicy(POLICY, past)),
                invalid("empty priority list", c -> c.updatePriorityLevels(List.of(), TODAY)),
                invalid("repeated priority code", c -> c.updatePriorityLevels(
                        List.of(URGENT, new PriorityLevelDto("URGENT", "Duplicate", 2)), TODAY)),
                invalid("repeated priority rank", c -> c.updatePriorityLevels(
                        List.of(URGENT, new PriorityLevelDto("ROUTINE", "Routine", 1)), TODAY)),
                invalid("past priorities date", c -> c.updatePriorityLevels(List.of(URGENT), past)),
                invalid("zero lead time", c -> c.updateReminderLeadTime(Duration.ZERO, TODAY)),
                invalid("negative lead time", c -> c.updateReminderLeadTime(Duration.ofHours(-1), TODAY)),
                invalid("past reminder date", c -> c.updateReminderLeadTime(LEAD_TIME, past)));
    }

    private static Arguments invalid(String description, Consumer<IConfigurationService> update) {
        return Arguments.of(description, update);
    }

    private static OpeningHoursDto hours(DayOfWeek day, int openingHour, int closingHour) {
        return new OpeningHoursDto(day, LocalTime.of(openingHour, 0), LocalTime.of(closingHour, 0));
    }

    private List<AuditEntryDto> auditEntries() {
        return audit.query(new AuditQuery(USER, null, null, "config/"));
    }

    private static void authenticate(String role) {
        var securityContext = SecurityContextHolder.createEmptyContext();
        securityContext.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                USER, null, List.of(new SimpleGrantedAuthority("ROLE_" + role))));
        SecurityContextHolder.setContext(securityContext);
    }
}
