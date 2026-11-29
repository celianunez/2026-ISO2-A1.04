package es.uclm.sescam.configuration.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import es.uclm.sescam.audit.api.AuditQuery;
import es.uclm.sescam.audit.api.AuditResult;
import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.audit.application.AuditService;
import es.uclm.sescam.configuration.api.IConfigurationService;
import es.uclm.sescam.configuration.api.InvalidParameterException;
import es.uclm.sescam.configuration.api.OpeningHoursDto;
import es.uclm.sescam.configuration.api.PriorityLevelDto;
import es.uclm.sescam.configuration.application.ConfigurationService;
import es.uclm.sescam.configuration.domain.SystemParameter;
import es.uclm.sescam.configuration.domain.SystemParameter.Group;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DataJpaTest
@ContextConfiguration(classes = SystemParameterRepositoryTest.PersistenceConfig.class)
class SystemParameterRepositoryTest {

    private static final String ROOM = "TEST-ROOM";

    @Autowired
    private SystemParameterRepository repository;

    @Autowired
    private IConfigurationService service;

    @Autowired
    private IAuditService audit;

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void keepsTheOldScheduleBeforeTheChangeAndAuditsTheNewValue() {
        authenticate(Role.ADMINISTRATOR);
        String room = ROOM + "-COMMIT";
        var effectiveDate = LocalDate.of(2026, 12, 4);
        var original = new OpeningHoursDto(DayOfWeek.MONDAY, LocalTime.of(8, 0), LocalTime.of(15, 0));
        var updated = new OpeningHoursDto(DayOfWeek.MONDAY, LocalTime.of(9, 0), LocalTime.of(15, 0));
        service.updateRoomSchedule(room, List.of(original), LocalDate.of(2026, 11, 28));

        service.updateRoomSchedule(room, List.of(updated), effectiveDate);

        assertEquals(List.of(original), service.getRoomSchedule(room, effectiveDate.minusDays(1)));
        assertEquals(List.of(updated), service.getRoomSchedule(room, effectiveDate));

        String resource = "config/room-schedule/" + room + "/MON 09:00-15:00@2026-12-04";
        var entries = audit.query(new AuditQuery("test-user", null, null, resource));
        assertEquals(1, entries.size());
        var entry = entries.get(0);
        assertEquals(resource, entry.resource());
        assertEquals("test-user", entry.userId());
        assertEquals(Instant.parse("2026-11-28T12:00:00Z"), entry.timestamp());
        assertEquals("UPDATE", entry.action());
        assertEquals(AuditResult.SUCCESS, entry.result());
    }

    @Test
    void doesNotAuditAScheduleUpdateWhenItsTransactionRollsBack() {
        authenticate(Role.ADMINISTRATOR);
        String room = ROOM + "-ROLLBACK";
        var effectiveDate = LocalDate.of(2026, 12, 4);
        var schedule = List.of(new OpeningHoursDto(DayOfWeek.MONDAY, LocalTime.of(9, 0), LocalTime.of(15, 0)));

        service.updateRoomSchedule(room, schedule, effectiveDate);
        assertEquals(schedule, service.getRoomSchedule(room, effectiveDate));

        TestTransaction.flagForRollback();
        TestTransaction.end();

        assertFalse(repository.existsByParameterGroupAndParameterKey(Group.ROOM_SCHEDULE, room));
        assertTrue(audit.query(new AuditQuery("test-user", null, null, "config/room-schedule/" + room + "/"))
                .isEmpty(), "A rolled-back parameter version must not leave a success audit entry");
    }

    @Test
    void rejectsAnOversizedAuditValueWithoutSavingTheChange() {
        authenticate(Role.ADMINISTRATOR);
        var today = LocalDate.of(2026, 11, 28);
        var oversized = new PriorityLevelDto("URGENT", "x".repeat(IAuditService.MAX_RESOURCE_LENGTH), 1);

        assertThrows(InvalidParameterException.class, () -> service.updatePriorityLevels(List.of(oversized), today));
        assertTrue(audit.query(new AuditQuery("test-user", null, null, "config/priority-levels/")).isEmpty());
        assertFalse(repository.existsByParameterGroupAndParameterKey(Group.PRIORITY_LEVELS, "global"));
    }

    @Test
    void deniesAWriteByANonAdministrator() {
        authenticate(Role.PHYSICIAN);
        var today = LocalDate.of(2026, 11, 28);

        assertThrows(AccessDeniedException.class, () -> service.updateReminderLeadTime(Duration.ofHours(2), today));
        assertTrue(audit.query(new AuditQuery("test-user", null, null, "config/reminder-lead-time/")).isEmpty());
    }

    @Test
    void rejectsANegativeReminderLeadTimeBeforeAuditing() {
        authenticate(Role.ADMINISTRATOR);
        var today = LocalDate.of(2026, 11, 28);

        assertThrows(InvalidParameterException.class,
                () -> service.updateReminderLeadTime(Duration.ofHours(-1), today));
        assertTrue(audit.query(new AuditQuery("test-user", null, null, "config/reminder-lead-time/")).isEmpty());
    }

    private static void authenticate(Role role) {
        var authentication = UsernamePasswordAuthenticationToken.authenticated(
                "test-user", null, List.of(new SimpleGrantedAuthority("ROLE_" + role.name())));
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }

    @Test
    void returnsRoomScheduleEffectiveOnRequestedDate() {
        var initialDate = LocalDate.of(2026, 11, 27);
        var changeDate = initialDate.plusDays(7);
        var initialHours = "Monday 08:00-14:00";
        var updatedHours = "Monday 09:00-15:00";
        repository.save(new SystemParameter(Group.ROOM_SCHEDULE, ROOM, initialDate, initialHours));
        repository.save(new SystemParameter(Group.ROOM_SCHEDULE, ROOM, changeDate, updatedHours));

        assertEquals(initialHours, hoursEffectiveOn(changeDate.minusDays(1)));
        assertEquals(updatedHours, hoursEffectiveOn(changeDate));
    }

    private String hoursEffectiveOn(LocalDate effectiveDate) {
        return repository.findTopByParameterGroupAndParameterKeyAndValidFromLessThanEqualOrderByValidFromDescIdDesc(
                Group.ROOM_SCHEDULE, ROOM, effectiveDate).orElseThrow().getValue();
    }

    @Configuration(proxyBeanMethods = false)
    @Import({ConfigurationService.class, AuditService.class})
    @EnableMethodSecurity
    @EntityScan(basePackages = "es.uclm.sescam")
    @EnableJpaRepositories(basePackages = "es.uclm.sescam")
    static class PersistenceConfig {

        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper().findAndRegisterModules();
        }

        @Bean
        Clock clock() {
            return Clock.fixed(Instant.parse("2026-11-28T12:00:00Z"), ZoneOffset.UTC);
        }
    }
}
