package es.uclm.sescam.scheduling.application;

import es.uclm.sescam.catalogue.api.ICatalogueService;
import es.uclm.sescam.catalogue.api.TestTypeDto;
import es.uclm.sescam.configuration.api.AppointmentPolicyDto;
import es.uclm.sescam.configuration.api.IConfigurationService;
import es.uclm.sescam.configuration.api.OpeningHoursDto;
import es.uclm.sescam.scheduling.api.InvalidSlotSearchException;
import es.uclm.sescam.scheduling.api.SlotDto;
import es.uclm.sescam.scheduling.domain.Slot;
import es.uclm.sescam.scheduling.infrastructure.AppointmentRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@Service
public class SchedulingService {

    private static final ZoneId HOSPITAL_ZONE = ZoneId.of("Europe/Madrid");

    private final AppointmentRepository appointments;
    private final ICatalogueService catalogue;
    private final IConfigurationService configuration;
    private final Clock clock;

    public SchedulingService(AppointmentRepository appointments, ICatalogueService catalogue,
                             IConfigurationService configuration, ObjectProvider<Clock> clocks) {
        this.appointments = appointments;
        this.catalogue = catalogue;
        this.configuration = configuration;
        this.clock = clocks.getIfUnique(Clock::systemUTC);
    }

    @PreAuthorize("hasRole('ADMISSIONS')")
    @Transactional(readOnly = true)
    public List<SlotDto> findFreeSlots(String testTypeCode, LocalDate from, LocalDate to) {
        if (from == null || to == null || from.isAfter(to)) {
            throw new InvalidSlotSearchException("Provide a valid date range");
        }
        if (testTypeCode == null || testTypeCode.isBlank()) {
            throw new InvalidSlotSearchException("A test type is required");
        }
        TestTypeDto testType = catalogue.findTestType(testTypeCode)
                .filter(TestTypeDto::active)
                .orElseThrow(() -> new InvalidSlotSearchException("The test type does not exist or is inactive"));

        ZonedDateTime now = clock.instant().atZone(HOSPITAL_ZONE);
        LocalDate bookingDate = now.toLocalDate();
        AppointmentPolicyDto policy = configuration.getAppointmentPolicy();
        LocalDateTime earliestStart = now.plusHours(policy.minNoticeHours()).toLocalDateTime();
        LocalDate lastBookableDay = bookingDate.plusDays(policy.maxHorizonDays());
        LocalDate firstDay = from.isBefore(earliestStart.toLocalDate()) ? earliestStart.toLocalDate() : from;
        LocalDate lastDay = to.isAfter(lastBookableDay) ? lastBookableDay : to;
        if (firstDay.isAfter(lastDay)) {
            return List.of();
        }

        List<OpeningHoursDto> hours = configuration.getRoomSchedule(testType.room(), bookingDate);
        List<SlotDto> freeSlots = new ArrayList<>();
        for (LocalDate day = firstDay; !day.isAfter(lastDay); day = day.plusDays(1)) {
            for (OpeningHoursDto window : hours) {
                if (window.weekday() == day.getDayOfWeek()) {
                    addFreeSlots(freeSlots, testType, day, window, earliestStart);
                }
            }
        }
        freeSlots.sort(Comparator.comparing(SlotDto::startsAt).thenComparing(SlotDto::roomCode));
        return List.copyOf(freeSlots);
    }

    private void addFreeSlots(List<SlotDto> freeSlots, TestTypeDto type, LocalDate day,
                              OpeningHoursDto window, LocalDateTime earliestStart) {
        long duration = type.durationMinutes();
        LocalDateTime lastStart = day.atTime(window.closing()).minusMinutes(duration);
        for (LocalDateTime start = day.atTime(window.opening()); !start.isAfter(lastStart);
             start = start.plusMinutes(duration)) {
            if (!start.isBefore(earliestStart)) {
                Slot slot = new Slot(type.room(), start, start.plusMinutes(duration));
                if (!appointments.existsOverlap(slot)) {
                    freeSlots.add(new SlotDto(slot.roomCode(), slot.startsAt(), slot.endsAt()));
                }
            }
        }
    }
}
