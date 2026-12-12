package es.uclm.sescam.execution;

import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.catalogue.api.ICatalogueService;
import es.uclm.sescam.catalogue.api.Modality;
import es.uclm.sescam.catalogue.api.TestTypeDto;
import es.uclm.sescam.configuration.api.AppointmentPolicyDto;
import es.uclm.sescam.configuration.api.IConfigurationService;
import es.uclm.sescam.configuration.api.OpeningHoursDto;
import es.uclm.sescam.execution.api.ExecutionData;
import es.uclm.sescam.execution.api.ExecutionRejectedException;
import es.uclm.sescam.execution.application.ExecutionService;
import es.uclm.sescam.execution.domain.Execution;
import es.uclm.sescam.execution.infrastructure.ExecutionRepository;
import es.uclm.sescam.execution.infrastructure.IncidentRepository;
import es.uclm.sescam.notification.api.INotificationService;
import es.uclm.sescam.patient.api.IPatientService;
import es.uclm.sescam.request.api.IRequestService;
import es.uclm.sescam.request.api.RequestDto;
import es.uclm.sescam.request.api.RequestStatus;
import es.uclm.sescam.scheduling.api.AppointmentChangeRejectedException;
import es.uclm.sescam.scheduling.application.AdmissionsAppointmentService;
import es.uclm.sescam.scheduling.application.AppointmentLookupService;
import es.uclm.sescam.scheduling.application.BookingRules;
import es.uclm.sescam.scheduling.application.DailyWorklistService;
import es.uclm.sescam.scheduling.application.PatientAppointmentService;
import es.uclm.sescam.scheduling.application.SchedulingFacade;
import es.uclm.sescam.scheduling.application.SchedulingService;
import es.uclm.sescam.scheduling.domain.Appointment;
import es.uclm.sescam.scheduling.domain.Slot;
import es.uclm.sescam.scheduling.infrastructure.AppointmentChangeRequestRepository;
import es.uclm.sescam.scheduling.infrastructure.AppointmentRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Crossing of CU-26 (admissions moves the appointment) and CU-10 (the physician records its execution) around the
 * start of the appointment, with the real services and repositories of {@code radio-scheduling} and
 * {@code radio-execution} on H2 (review of #186, D-50). Each operation runs in its own thread and transaction; one of
 * them is held while it owns the lock of the appointment, so the order is deterministic. The other modules are mocked.
 *
 * <p>The appointment starts on 07/12/2026 at 10:00 in the hospital. Admissions starts the move at 09:59 (not started
 * yet) and the physician records at 10:01 (started).
 */
@SpringBootTest(classes = ExecutionRescheduleIT.TestApplication.class, properties = {
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.jpa.open-in-view=false",
    "spring.datasource.url=jdbc:h2:mem:execution-reschedule;LOCK_TIMEOUT=10000;DB_CLOSE_DELAY=-1"
})
class ExecutionRescheduleIT {

    private static final String PHYSICIAN = "DEMO-PHYSICIAN-01";
    private static final String ADMISSIONS = "DEMO-ADMISSIONS-01";
    private static final String PATIENT = "DEMO-PATIENT-001";
    private static final long REQUEST_ID = 41;
    private static final ZoneId HOSPITAL = ZoneId.of("Europe/Madrid");
    private static final LocalDateTime SLOT_START = LocalDateTime.parse("2026-12-07T10:00:00");
    private static final LocalDateTime NEW_START = LocalDateTime.parse("2026-12-08T10:30:00");
    private static final Instant BEFORE_START = LocalDateTime.parse("2026-12-07T09:59:00").atZone(HOSPITAL).toInstant();
    private static final Instant AFTER_START = LocalDateTime.parse("2026-12-07T10:01:00").atZone(HOSPITAL).toInstant();
    private static final ExecutionData DATA = new ExecutionData(LocalDateTime.parse("2026-12-07T10:00:10"),
            LocalDateTime.parse("2026-12-07T10:00:50"), "RX-1", "");

    /** A clock whose instant the test moves, shared by both modules. */
    static final class MovableClock extends Clock {

        private final AtomicReference<Instant> now = new AtomicReference<>(BEFORE_START);

        void set(Instant instant) {
            now.set(instant);
        }

        @Override
        public Instant instant() {
            return now.get();
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EntityScan(basePackageClasses = {Execution.class, Appointment.class})
    @EnableJpaRepositories(basePackageClasses = {ExecutionRepository.class, AppointmentRepository.class})
    @Import({ExecutionService.class, SchedulingFacade.class, AppointmentLookupService.class,
        AdmissionsAppointmentService.class, SchedulingService.class, PatientAppointmentService.class,
        BookingRules.class, DailyWorklistService.class})
    static class TestApplication {

        @Bean
        MovableClock clock() {
            return new MovableClock();
        }
    }

    @Autowired private ExecutionService executions;
    @Autowired private AdmissionsAppointmentService admissions;
    @Autowired private ExecutionRepository executionRepository;
    @Autowired private IncidentRepository incidentRepository;
    @Autowired private AppointmentRepository appointments;
    @Autowired private AppointmentChangeRequestRepository changes;
    @Autowired private MovableClock clock;
    @MockitoBean private IRequestService requests;
    @MockitoBean private IAuditService audit;
    @MockitoBean private INotificationService notifications;
    @MockitoBean private ICatalogueService catalogue;
    @MockitoBean private IConfigurationService configuration;
    @MockitoBean private IPatientService patients;

    private final ExecutorService pool = Executors.newFixedThreadPool(2);
    private long appointmentId;

    @BeforeEach
    void bookedAppointment() {
        incidentRepository.deleteAll();
        executionRepository.deleteAll();
        changes.deleteAll();
        appointments.deleteAll();
        clock.set(BEFORE_START);
        appointmentId = appointments.saveAndFlush(Appointment.book(REQUEST_ID, PATIENT, "RX-THORAX",
                new Slot("RX-1", SLOT_START, SLOT_START.plusMinutes(15)), Instant.parse("2026-12-01T08:00:00Z")))
                .getId();
        when(requests.findById(REQUEST_ID)).thenReturn(Optional.of(new RequestDto(REQUEST_ID, PATIENT, "RX-THORAX",
                "Persistent cough", "Rule out pneumonia", "ROUTINE", RequestStatus.SCHEDULED, PHYSICIAN,
                Instant.parse("2026-12-01T08:00:00Z"))));
        when(configuration.getAppointmentPolicy()).thenReturn(new AppointmentPolicyDto(1, 60, 24));
        when(configuration.getRoomSchedule(eq("RX-1"), any())).thenReturn(Arrays.stream(DayOfWeek.values())
                .map(day -> new OpeningHoursDto(day, LocalTime.of(8, 0), LocalTime.of(20, 0))).toList());
        when(catalogue.findTestType("RX-THORAX")).thenReturn(Optional.of(new TestTypeDto("RX-THORAX", "Chest X-ray",
                Modality.XRAY, "RX-1", 15, "", false, false, "", false, true)));
    }

    @AfterEach
    void stopThreads() {
        pool.shutdownNow();
    }

    @Test
    @DisplayName("admissions moves the appointment first: the recording waits for the lock and is APPOINTMENT_NOT_STARTED")
    void aMoveInProgressMakesTheRecordingWaitAndFail() throws Exception {
        CountDownLatch moveHoldsTheLock = new CountDownLatch(1);
        CountDownLatch finishTheMove = new CountDownLatch(1);
        // Called by the move after its checks, while it owns the lock of the appointment.
        doAnswer(invocation -> {
            moveHoldsTheLock.countDown();
            assertThat(finishTheMove.await(10, TimeUnit.SECONDS)).isTrue();
            return null;
        }).when(notifications).scheduleReminder(anyLong(), anyString(), anyString(), any());

        Future<?> move = pool.submit(as(ADMISSIONS, "ROLE_ADMISSIONS",
                () -> admissions.reschedule(appointmentId, "RX-1", NEW_START)));
        assertThat(moveHoldsTheLock.await(10, TimeUnit.SECONDS)).isTrue();
        clock.set(AFTER_START);
        Future<?> recording = pool.submit(as(PHYSICIAN, "ROLE_PHYSICIAN",
                () -> executions.registerExecution(appointmentId, DATA)));

        assertBlocked(recording);
        finishTheMove.countDown();
        move.get(10, TimeUnit.SECONDS);

        assertThatThrownBy(() -> recording.get(10, TimeUnit.SECONDS)).cause()
                .isInstanceOfSatisfying(ExecutionRejectedException.class, rejected -> assertThat(rejected.reason())
                        .isEqualTo(ExecutionRejectedException.Reason.APPOINTMENT_NOT_STARTED));
        assertThat(appointments.findById(appointmentId).orElseThrow().getSlot().startsAt()).isEqualTo(NEW_START);
        assertThat(executionRepository.count()).isZero();
        verify(requests, never()).markPerformed(anyLong());
    }

    @Test
    @DisplayName("the physician records first: the move waits for the lock and is rejected because the appointment has started")
    void aRecordingInProgressMakesTheMoveWaitAndFail() throws Exception {
        clock.set(AFTER_START);
        CountDownLatch recordingHoldsTheLock = new CountDownLatch(1);
        CountDownLatch finishTheRecording = new CountDownLatch(1);
        // Called by the recording after its checks, while it owns the lock of the appointment.
        doAnswer(invocation -> {
            recordingHoldsTheLock.countDown();
            assertThat(finishTheRecording.await(10, TimeUnit.SECONDS)).isTrue();
            return null;
        }).when(requests).markPerformed(REQUEST_ID);

        Future<?> recording = pool.submit(as(PHYSICIAN, "ROLE_PHYSICIAN",
                () -> executions.registerExecution(appointmentId, DATA)));
        assertThat(recordingHoldsTheLock.await(10, TimeUnit.SECONDS)).isTrue();
        Future<?> move = pool.submit(as(ADMISSIONS, "ROLE_ADMISSIONS",
                () -> admissions.reschedule(appointmentId, "RX-1", NEW_START)));

        assertBlocked(move);
        finishTheRecording.countDown();
        recording.get(10, TimeUnit.SECONDS);

        assertThatThrownBy(() -> move.get(10, TimeUnit.SECONDS)).cause()
                .isInstanceOfSatisfying(AppointmentChangeRejectedException.class, rejected -> assertThat(
                        rejected.reason()).isEqualTo(AppointmentChangeRejectedException.Reason.PAST_APPOINTMENT));
        assertThat(appointments.findById(appointmentId).orElseThrow().getSlot().startsAt()).isEqualTo(SLOT_START);
        assertThat(executionRepository.count()).isEqualTo(1);
        verify(notifications, never()).scheduleReminder(anyLong(), anyString(), anyString(), any());
        verify(audit, never()).recordInCurrentTransaction(any(), eq("RESCHEDULE"), anyString());
    }

    /** The other operation is waiting for the lock: it has not finished after a while. */
    private static void assertBlocked(Future<?> waiting) {
        assertThatThrownBy(() -> waiting.get(500, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
    }

    private static Callable<Object> as(String userId, String role, Callable<Object> operation) {
        return () -> {
            SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(userId, "n/a",
                    List.of(new SimpleGrantedAuthority(role))));
            try {
                return operation.call();
            } finally {
                SecurityContextHolder.clearContext();
            }
        };
    }
}
