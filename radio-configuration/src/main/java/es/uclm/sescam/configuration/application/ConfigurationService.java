package es.uclm.sescam.configuration.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import es.uclm.sescam.audit.api.AuditResult;
import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.common.api.CurrentUser;
import es.uclm.sescam.common.api.NotFoundException;
import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.common.api.UserRef;
import es.uclm.sescam.configuration.api.AppointmentPolicyDto;
import es.uclm.sescam.configuration.api.IConfigurationService;
import es.uclm.sescam.configuration.api.InvalidParameterException;
import es.uclm.sescam.configuration.api.OpeningHoursDto;
import es.uclm.sescam.configuration.api.PriorityLevelDto;
import es.uclm.sescam.configuration.domain.SystemParameter;
import es.uclm.sescam.configuration.domain.SystemParameter.Group;
import es.uclm.sescam.configuration.infrastructure.SystemParameterRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
public class ConfigurationService implements IConfigurationService {

    private static final String GLOBAL = "global";
    private static final TypeReference<List<OpeningHoursDto>> SCHEDULE_TYPE = new TypeReference<>() {};
    private static final TypeReference<List<PriorityLevelDto>> PRIORITIES_TYPE = new TypeReference<>() {};

    private final SystemParameterRepository repository;
    private final IAuditService audit;
    private final ObjectMapper mapper;
    private final Clock clock;

    public ConfigurationService(SystemParameterRepository repository, IAuditService audit, ObjectMapper mapper,
            ObjectProvider<Clock> clocks) {
        this.repository = repository;
        this.audit = audit;
        this.mapper = mapper;
        this.clock = clocks.getIfUnique(() -> Clock.system(ZoneId.of("Europe/Madrid")));
    }

    @Override
    public List<OpeningHoursDto> getRoomSchedule(String room, LocalDate date) {
        String key = roomKey(room);
        if (date == null) {
            throw new InvalidParameterException("The schedule date is required");
        }
        return repository.findTopByParameterGroupAndParameterKeyAndValidFromLessThanEqualOrderByValidFromDescIdDesc(
                Group.ROOM_SCHEDULE, key, date).map(parameter -> read(parameter.getValue(), SCHEDULE_TYPE))
                .orElseGet(() -> {
                    if (!repository.existsByParameterGroupAndParameterKey(Group.ROOM_SCHEDULE, key)) {
                        throw new NotFoundException("Unknown room: " + key);
                    }
                    return List.of();
                });
    }

    @Override
    public AppointmentPolicyDto getAppointmentPolicy() {
        return read(currentValue(Group.APPOINTMENT_POLICY), new TypeReference<>() {});
    }

    @Override
    public List<PriorityLevelDto> getPriorityLevels() {
        return read(currentValue(Group.PRIORITY_LEVELS), PRIORITIES_TYPE);
    }

    @Override
    public Duration getReminderLeadTime() {
        return Duration.parse(read(currentValue(Group.REMINDER_LEAD_TIME), new TypeReference<String>() {}));
    }

    @Override
    @Transactional
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public void updateRoomSchedule(String room, List<OpeningHoursDto> schedule, LocalDate validFrom) {
        String key = roomKey(room);
        List<OpeningHoursDto> ordered = SystemParameter.validateSchedule(schedule);
        String hours = ordered.stream()
                .map(slot -> slot.weekday().name().substring(0, 3) + " " + slot.opening() + "-" + slot.closing())
                .collect(Collectors.joining(","));
        save(Group.ROOM_SCHEDULE, key, ordered, "room-schedule/" + key + "/" + (hours.isEmpty() ? "[]" : hours),
                validFrom);
    }

    @Override
    @Transactional
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public void updateAppointmentPolicy(AppointmentPolicyDto policy, LocalDate validFrom) {
        SystemParameter.validateAppointmentPolicy(policy);
        String value = "min=" + policy.minNoticeHours() + "h,max=" + policy.maxHorizonDays()
                + "d,cancel=" + policy.cancellationDeadlineHours() + "h";
        save(Group.APPOINTMENT_POLICY, GLOBAL, policy, "appointment-policy/" + value, validFrom);
    }

    @Override
    @Transactional
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public void updatePriorityLevels(List<PriorityLevelDto> levels, LocalDate validFrom) {
        List<PriorityLevelDto> ordered = SystemParameter.validatePriorities(levels);
        List<List<Object>> auditValue = ordered.stream()
                .map(level -> List.<Object>of(level.code(), level.name(), level.rank())).toList();
        save(Group.PRIORITY_LEVELS, GLOBAL, ordered, "priority-levels/" + encode(auditValue), validFrom);
    }

    @Override
    @Transactional
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public void updateReminderLeadTime(Duration leadTime, LocalDate validFrom) {
        SystemParameter.validateReminderLeadTime(leadTime);
        save(Group.REMINDER_LEAD_TIME, GLOBAL, leadTime.toString(), "reminder-lead-time/" + leadTime, validFrom);
    }

    private String currentValue(Group group) {
        return repository.findTopByParameterGroupAndParameterKeyAndValidFromLessThanEqualOrderByValidFromDescIdDesc(
                group, GLOBAL, LocalDate.now(clock)).orElseThrow(
                        () -> new NotFoundException("No effective value for " + group)).getValue();
    }

    private void save(Group group, String key, Object value, String auditDetail, LocalDate validFrom) {
        SystemParameter.validateValidityDate(validFrom, LocalDate.now(clock));
        String resource = "config/" + auditDetail + "@" + validFrom;
        if (resource.length() > IAuditService.MAX_RESOURCE_LENGTH) {
            throw new InvalidParameterException("The complete parameter value exceeds the "
                    + IAuditService.MAX_RESOURCE_LENGTH + "-character audit limit");
        }
        String userId = CurrentUser.requireUserId();
        UserRef user = new UserRef(userId, userId, Role.ADMINISTRATOR);
        repository.save(new SystemParameter(group, key, validFrom, encode(value)));
        // Audit writes commit independently, so record success only after the configuration commits.
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                audit.record(user, "UPDATE", resource, AuditResult.SUCCESS);
            }
        });
    }

    private String encode(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Cannot serialize system parameter", error);
        }
    }

    private <T> T read(String value, TypeReference<T> type) {
        try {
            return mapper.readValue(value, type);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Cannot read stored system parameter", error);
        }
    }

    private static String roomKey(String room) {
        if (room == null || room.isBlank() || room.length() > 255) {
            throw new InvalidParameterException("A room code of up to 255 characters is required");
        }
        return room.strip();
    }
}
