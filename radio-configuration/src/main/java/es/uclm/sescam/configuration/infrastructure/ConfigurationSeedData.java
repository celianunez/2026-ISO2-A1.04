package es.uclm.sescam.configuration.infrastructure;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import es.uclm.sescam.configuration.api.AppointmentPolicyDto;
import es.uclm.sescam.configuration.api.OpeningHoursDto;
import es.uclm.sescam.configuration.api.PriorityLevelDto;
import es.uclm.sescam.configuration.domain.SystemParameter;
import es.uclm.sescam.configuration.domain.SystemParameter.Group;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.UncheckedIOException;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.stream.IntStream;

/** Adds fictitious initial configuration for development and demonstration databases. */
@Component
@Profile({"dev", "demo"})
public class ConfigurationSeedData implements SmartInitializingSingleton {

    private final SystemParameterRepository repository;
    private final ObjectMapper mapper;
    private final TransactionTemplate transaction;

    public ConfigurationSeedData(SystemParameterRepository repository, ObjectMapper mapper,
                                 TransactionTemplate transaction) {
        this.repository = repository;
        this.mapper = mapper;
        this.transaction = transaction;
    }

    @Override
    public void afterSingletonsInstantiated() {
        transaction.executeWithoutResult(status -> {
            try {
                seedAll();
            } catch (JsonProcessingException e) {
                status.setRollbackOnly();
                throw new UncheckedIOException(e);
            }
        });
    }

    private void seedAll() throws JsonProcessingException {
        LocalDate today = LocalDate.now(ZoneId.of("Europe/Madrid"));
        List<OpeningHoursDto> weekdays = IntStream.rangeClosed(1, 5)
                .mapToObj(day -> new OpeningHoursDto(DayOfWeek.of(day), LocalTime.of(8, 0), LocalTime.of(15, 0)))
                .toList();
        for (String room : List.of("RX-1", "US-2", "CT-1", "MG-1", "MR-1")) {
            seed(Group.ROOM_SCHEDULE, room, weekdays, today);
        }
        seed(Group.APPOINTMENT_POLICY, "global", new AppointmentPolicyDto(24, 90, 24), today);
        seed(Group.PRIORITY_LEVELS, "global", List.of(
                new PriorityLevelDto("URGENT", "Urgent", 1),
                new PriorityLevelDto("PREFERENTIAL", "Preferential", 2),
                new PriorityLevelDto("ROUTINE", "Routine", 3)), today);
        seed(Group.REMINDER_LEAD_TIME, "global", Duration.ofHours(24).toString(), today);
    }

    private void seed(Group group, String key, Object value, LocalDate today) throws JsonProcessingException {
        if (!repository.existsByParameterGroupAndParameterKey(group, key)) {
            repository.save(new SystemParameter(group, key, today, mapper.writeValueAsString(value)));
        }
    }
}
