package es.uclm.sescam.scheduling;

import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.catalogue.api.ICatalogueService;
import es.uclm.sescam.catalogue.api.Modality;
import es.uclm.sescam.catalogue.api.TestTypeDto;
import es.uclm.sescam.configuration.api.AppointmentPolicyDto;
import es.uclm.sescam.configuration.api.IConfigurationService;
import es.uclm.sescam.configuration.api.OpeningHoursDto;
import es.uclm.sescam.notification.api.INotificationService;
import es.uclm.sescam.notification.api.NotificationType;
import es.uclm.sescam.patient.api.IPatientService;
import es.uclm.sescam.patient.api.PatientDto;
import es.uclm.sescam.patient.api.Sex;
import es.uclm.sescam.request.api.IRequestService;
import es.uclm.sescam.request.api.IllegalStatusTransitionException;
import es.uclm.sescam.request.api.RequestDto;
import es.uclm.sescam.request.api.RequestStatus;
import es.uclm.sescam.scheduling.api.AppointmentDto;
import es.uclm.sescam.scheduling.api.AppointmentStatus;
import es.uclm.sescam.scheduling.api.BookingRejectedException;
import es.uclm.sescam.scheduling.api.BookingRejectedException.Reason;
import es.uclm.sescam.scheduling.api.InvalidSlotSearchException;
import es.uclm.sescam.scheduling.api.SlotDto;
import es.uclm.sescam.scheduling.application.BookingRules;
import es.uclm.sescam.scheduling.application.SchedulingService;
import es.uclm.sescam.scheduling.domain.Appointment;
import es.uclm.sescam.scheduling.domain.Slot;
import es.uclm.sescam.scheduling.infrastructure.AppointmentRepository;
import es.uclm.sescam.scheduling.web.SchedulingController;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.test.context.TestSecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(classes = SchedulingBookingIT.Application.class)
@AutoConfigureMockMvc
class SchedulingBookingIT {

    private static final String ROOM = "RX-1";
    private static final String TYPE = "RX-THORAX";
    private static final String PATIENT = "DEMO-SCHEDULING-001";
    private static final LocalDate ORIGINAL_DATE = LocalDate.of(2026, 12, 3);
    private static final LocalDate VALID_FROM = ORIGINAL_DATE.plusDays(1);
    private static final LocalDate APPOINTMENT_DAY = LocalDate.of(2026, 12, 7);
    private static final LocalDateTime ORIGINAL_START = APPOINTMENT_DAY.atTime(9, 0);

    @Autowired private SchedulingService scheduling;
    @Autowired private BookingRules bookingRules;
    @Autowired private MockMvc mvc;
    @Autowired private IConfigurationService configuration;
    @Autowired private AppointmentRepository appointments;
    @Autowired private BookingClock clock;
    @MockitoBean private ICatalogueService catalogue;
    @MockitoBean private IRequestService requests;
    @MockitoBean private IPatientService patients;
    @MockitoBean private INotificationService notifications;
    @MockitoBean private IAuditService audit;

    @BeforeEach
    void prepareAgenda() {
        appointments.deleteAll();
        clock.moveTo(ORIGINAL_DATE);
        authenticateAs("ADMINISTRATOR");
        configuration.updateAppointmentPolicy(new AppointmentPolicyDto(24, 90, 24), ORIGINAL_DATE);
        configuration.updateRoomSchedule(ROOM, mondayHours(8, 11), ORIGINAL_DATE);
        authenticateAs("ADMISSIONS");

        when(catalogue.findTestType(TYPE)).thenReturn(Optional.of(new TestTypeDto(TYPE, "Chest X-ray", Modality.XRAY,
                ROOM, 10, "", false, false, "", false, true)));
        when(patients.findById(PATIENT)).thenReturn(Optional.of(new PatientDto(PATIENT, "Demo patient",
                LocalDate.of(1985, 1, 1), Sex.FEMALE, "", "", true)));
        pendingRequest(1);
        pendingRequest(2);
    }

    @AfterEach
    void clearAuthentication() {
        TestSecurityContextHolder.clearContext();
    }

    @Test
    void datedScheduleChangeKeepsBookedSlotAndAppliesToNewBookings() {
        authenticateAs("ADMINISTRATOR");
        configuration.updateRoomSchedule(ROOM, mondayHours(12, 14), VALID_FROM);
        authenticateAs("ADMISSIONS");

        assertThat(starts()).contains(ORIGINAL_START).doesNotContain(APPOINTMENT_DAY.atTime(12, 0));
        AppointmentDto original = scheduling.book(1, ROOM, ORIGINAL_START);
        clock.moveTo(VALID_FROM);

        assertThat(starts()).startsWith(APPOINTMENT_DAY.atTime(12, 0)).doesNotContain(ORIGINAL_START);
        assertRejection(Reason.OUTSIDE_OPENING_HOURS,
                () -> scheduling.book(2, ROOM, APPOINTMENT_DAY.atTime(10, 0)));
        assertThat(scheduling.book(2, ROOM, APPOINTMENT_DAY.atTime(12, 0)).status())
                .isEqualTo(AppointmentStatus.BOOKED);
        Appointment stored = appointments.findById(original.id()).orElseThrow();
        assertThat(stored.getSlot().startsAt()).isEqualTo(ORIGINAL_START);
        assertThat(stored.getSlot().endsAt()).isEqualTo(ORIGINAL_START.plusMinutes(10));
        assertThat(stored.getStatus()).isEqualTo(AppointmentStatus.BOOKED);
    }

    @Test
    void bookingRemovesOnlyTheOccupiedSlotAndRecordsItsSideEffects() {
        AppointmentDto booked = scheduling.book(1, ROOM, ORIGINAL_START);

        assertThat(starts()).doesNotContain(ORIGINAL_START)
                .contains(ORIGINAL_START.minusMinutes(10), ORIGINAL_START.plusMinutes(10));
        assertRejection(Reason.SLOT_TAKEN, () -> scheduling.book(2, ROOM, ORIGINAL_START));
        verify(requests).markScheduled(1);
        verify(notifications).notify(PATIENT, NotificationType.APPOINTMENT_BOOKED,
                "Your Chest X-ray appointment is booked for 07/12/2026 09:00 in room RX-1.");
        verify(notifications).scheduleReminder(booked.id(), PATIENT, TYPE, ORIGINAL_START);
        verify(audit).recordInCurrentTransaction(any(), eq("BOOK"),
                eq("patient/" + PATIENT + "/appointment/" + booked.id()));
    }

    @Test
    void simultaneousBookingsForTheSameRoomAndSlotCreateOnlyOneAppointment() throws Exception {
        ExecutorService workers = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<Optional<Reason>> first = workers.submit(() -> tryToBook(1, ready, start));
            Future<Optional<Reason>> second = workers.submit(() -> tryToBook(2, ready, start));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            assertThat(List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(Optional.empty(), Optional.of(Reason.SLOT_TAKEN));
            assertThat(appointments.count()).isEqualTo(1);
        } finally {
            workers.shutdownNow();
        }
    }

    @Test
    void longPatientIdentifierStaysSearchableInAudit() {
        String patientId = "P".repeat(192);
        when(requests.findById(1L)).thenReturn(Optional.of(new RequestDto(1, patientId, TYPE, "Demo indication",
                "Demo justification", "URGENT", RequestStatus.PENDING_APPOINTMENT, "demo-physician", clock.instant())));
        when(patients.findById(patientId)).thenReturn(Optional.of(new PatientDto(patientId, "Demo patient",
                LocalDate.of(1985, 1, 1), Sex.FEMALE, "", "", true)));

        scheduling.book(1, ROOM, ORIGINAL_START);

        verify(audit).recordInCurrentTransaction(any(), eq("BOOK"), eq("patient/" + patientId));
    }

    @Test
    void checkingAMoveIgnoresOnlyTheAppointmentBeingMoved() {
        AppointmentDto original = scheduling.book(1, ROOM, ORIGINAL_START);
        LocalDateTime nextStart = ORIGINAL_START.plusMinutes(10);
        scheduling.book(2, ROOM, nextStart);

        Slot oldSlot = new Slot(ROOM, ORIGINAL_START, nextStart);
        Slot occupiedSlot = new Slot(ROOM, nextStart, nextStart.plusMinutes(10));
        var now = clock.instant().atZone(clock.getZone());

        bookingRules.check(oldSlot, 10, now, original.id());
        assertRejection(Reason.SLOT_TAKEN, () -> bookingRules.check(occupiedSlot, 10, now, original.id()));
    }

    @Test
    void failedReminderRollsBackTheAppointmentAndReleasesItsSlot() {
        doThrow(new IllegalStateException("Reminder unavailable")).when(notifications)
                .scheduleReminder(anyLong(), eq(PATIENT), eq(TYPE), eq(ORIGINAL_START));

        assertThatThrownBy(() -> scheduling.book(1, ROOM, ORIGINAL_START))
                .isInstanceOf(IllegalStateException.class).hasMessage("Reminder unavailable");
        assertThat(appointments.count()).isZero();
        assertThat(starts()).contains(ORIGINAL_START);
    }

    @Test
    void searchRejectsInvalidInputAndReturnsEmptyOutsideTheWindow() {
        assertThatThrownBy(() -> scheduling.findFreeSlots(TYPE, APPOINTMENT_DAY, ORIGINAL_DATE))
                .isInstanceOf(InvalidSlotSearchException.class);
        assertThatThrownBy(() -> scheduling.findFreeSlots("", APPOINTMENT_DAY, APPOINTMENT_DAY))
                .isInstanceOf(InvalidSlotSearchException.class);
        assertThatThrownBy(() -> scheduling.findFreeSlots("UNKNOWN", APPOINTMENT_DAY, APPOINTMENT_DAY))
                .isInstanceOf(InvalidSlotSearchException.class);
        assertThat(scheduling.findFreeSlots(TYPE, ORIGINAL_DATE, ORIGINAL_DATE)).isEmpty();
    }

    @Test
    void bookingRejectsIncompatibleRoomInactivePatientAndExpiredSlots() {
        assertRejection(Reason.ROOM_NOT_COMPATIBLE, () -> scheduling.book(1, "US-2", ORIGINAL_START));
        assertRejection(Reason.OUTSIDE_BOOKING_WINDOW,
                () -> scheduling.book(1, ROOM, ORIGINAL_DATE.atTime(9, 0)));
        assertRejection(Reason.OUTSIDE_OPENING_HOURS,
                () -> scheduling.book(1, ROOM, ORIGINAL_START.plusMinutes(5)));
        when(patients.findById(PATIENT)).thenReturn(Optional.empty());
        assertRejection(Reason.PATIENT_INACTIVE, () -> scheduling.book(1, ROOM, ORIGINAL_START));
        assertThat(appointments.count()).isZero();
    }

    @Test
    void nonAdmissionsUserCannotSearchOrBook() {
        authenticateAs("ADMINISTRATOR");

        assertThatThrownBy(this::starts).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> scheduling.book(1, ROOM, ORIGINAL_START)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void bothEndpointsRejectAuthenticatedUsersOutsideAdmissions() throws Exception {
        mvc.perform(get("/api/appointments/slots").with(user("demo-admin").roles("ADMINISTRATOR"))
                        .param("testTypeCode", TYPE)
                        .param("from", APPOINTMENT_DAY.toString())
                        .param("to", APPOINTMENT_DAY.toString()))
                .andExpect(status().isForbidden());

        mvc.perform(post("/api/appointments").with(user("demo-admin").roles("ADMINISTRATOR")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(bookingJson(1)))
                .andExpect(status().isForbidden());
        assertThat(appointments.count()).isZero();
    }

    @Test
    void aPhysicianConsultsTheFreeSlotsButCannotBook() throws Exception {
        scheduling.book(1, ROOM, ORIGINAL_START);
        authenticateAs("PHYSICIAN");
        assertThat(starts()).doesNotContain(ORIGINAL_START).contains(ORIGINAL_START.plusMinutes(10));

        mvc.perform(get("/api/appointments/slots").with(user("demo-physician").roles("PHYSICIAN"))
                        .param("testTypeCode", TYPE)
                        .param("from", APPOINTMENT_DAY.toString())
                        .param("to", APPOINTMENT_DAY.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].roomCode").value(ROOM))
                .andExpect(jsonPath("$[0].startsAt").value(APPOINTMENT_DAY.atTime(8, 0) + ":00"))
                .andExpect(jsonPath("$[*].startsAt", not(hasItem(ORIGINAL_START + ":00"))));

        mvc.perform(post("/api/appointments").with(user("demo-physician").roles("PHYSICIAN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(bookingJson(2)))
                .andExpect(status().isForbidden());
        authenticateAs("PHYSICIAN");
        assertThatThrownBy(() -> scheduling.book(2, ROOM, ORIGINAL_START.plusMinutes(10)))
                .isInstanceOf(AccessDeniedException.class);
        assertThat(appointments.count()).isEqualTo(1);
    }

    @Test
    void aPhysicianGetsTheSameChecksOfThePeriod() {
        authenticateAs("PHYSICIAN");

        assertThatThrownBy(() -> scheduling.findFreeSlots(TYPE, APPOINTMENT_DAY, ORIGINAL_DATE))
                .isInstanceOf(InvalidSlotSearchException.class);
        assertThat(scheduling.findFreeSlots(TYPE, ORIGINAL_DATE, ORIGINAL_DATE)).isEmpty();
    }

    @Test
    void bookingReturns201AndAnOccupiedSlotReturns400WithTheContractReason() throws Exception {
        mvc.perform(post("/api/appointments").with(user("demo-admissions").roles("ADMISSIONS")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(bookingJson(1)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("BOOKED"))
                .andExpect(jsonPath("$.requestId").value(1));

        mvc.perform(post("/api/appointments").with(user("demo-admissions").roles("ADMISSIONS")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(bookingJson(2)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.reason").value("SLOT_TAKEN"));
        assertThat(appointments.count()).isEqualTo(1);
    }

    @Test
    void requestAlreadyScheduledReturns400AndCreatesNoAppointment() throws Exception {
        when(requests.findById(1)).thenReturn(Optional.of(new RequestDto(1, PATIENT, TYPE, "Demo indication",
                "Demo justification", "URGENT", RequestStatus.SCHEDULED, "demo-physician", clock.instant())));

        mvc.perform(post("/api/appointments").with(user("demo-admissions").roles("ADMISSIONS")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(bookingJson(1)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.reason").value("REQUEST_NOT_PENDING"));
        assertThat(appointments.count()).isZero();
        verifyNoInteractions(notifications);
        verify(audit, never()).recordInCurrentTransaction(any(), eq("BOOK"), any());
    }

    @Test
    void requestScheduledWhileBookingReturns400AndRollsBackTheAppointment() throws Exception {
        doThrow(new IllegalStatusTransitionException(1, RequestStatus.SCHEDULED, RequestStatus.SCHEDULED))
                .when(requests).markScheduled(1);

        mvc.perform(post("/api/appointments").with(user("demo-admissions").roles("ADMISSIONS")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(bookingJson(1)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.reason").value("REQUEST_NOT_PENDING"));
        assertThat(appointments.count()).isZero();
        authenticateAs("ADMISSIONS");
        assertThat(starts()).contains(ORIGINAL_START);
        verifyNoInteractions(notifications);
        verify(audit, never()).recordInCurrentTransaction(any(), eq("BOOK"), any());
    }

    private static String bookingJson(long requestId) {
        return """
                {"requestId":%d,"roomCode":"%s","startsAt":"%s"}
                """.formatted(requestId, ROOM, ORIGINAL_START);
    }

    private List<LocalDateTime> starts() {
        return scheduling.findFreeSlots(TYPE, APPOINTMENT_DAY, APPOINTMENT_DAY).stream()
                .map(SlotDto::startsAt).toList();
    }

    private Optional<Reason> tryToBook(long requestId, CountDownLatch ready, CountDownLatch start)
            throws InterruptedException {
        authenticateAs("ADMISSIONS");
        ready.countDown();
        try {
            if (!start.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Concurrent bookings did not start");
            }
            scheduling.book(requestId, ROOM, ORIGINAL_START);
            return Optional.empty();
        } catch (BookingRejectedException failure) {
            return Optional.of(failure.reason());
        } finally {
            TestSecurityContextHolder.clearContext();
        }
    }

    private void pendingRequest(long id) {
        when(requests.findById(id)).thenReturn(Optional.of(new RequestDto(id, PATIENT, TYPE, "Demo indication",
                "Demo justification", "URGENT", RequestStatus.PENDING_APPOINTMENT, "demo-physician", clock.instant())));
    }

    private static void assertRejection(Reason reason, Runnable booking) {
        assertThatThrownBy(booking::run).isInstanceOfSatisfying(BookingRejectedException.class,
                failure -> assertThat(failure.reason()).isEqualTo(reason));
    }

    private static List<OpeningHoursDto> mondayHours(int opening, int closing) {
        return List.of(new OpeningHoursDto(DayOfWeek.MONDAY, LocalTime.of(opening, 0), LocalTime.of(closing, 0)));
    }

    private static void authenticateAs(String role) {
        TestSecurityContextHolder.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                "demo-" + role, null, AuthorityUtils.createAuthorityList("ROLE_" + role)));
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @EnableMethodSecurity
    @ComponentScan("es.uclm.sescam.configuration.application")
    @EntityScan({"es.uclm.sescam.scheduling.domain", "es.uclm.sescam.configuration.domain"})
    @EnableJpaRepositories({"es.uclm.sescam.scheduling.infrastructure", "es.uclm.sescam.configuration.infrastructure"})
    @Import({BookingRules.class, SchedulingService.class, SchedulingController.class})
    static class Application {
        @Bean
        BookingClock bookingClock() {
            return new BookingClock();
        }
    }

    static final class BookingClock extends Clock {
        private final ZoneId zone = ZoneId.of("Europe/Madrid");
        private Instant instant = ORIGINAL_DATE.atStartOfDay(zone).toInstant();

        void moveTo(LocalDate day) {
            instant = day.atStartOfDay(zone).toInstant();
        }

        @Override public ZoneId getZone() { return zone; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(instant, zone); }
        @Override public Instant instant() { return instant; }
    }
}
