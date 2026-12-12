package es.uclm.sescam.scheduling;

import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.catalogue.api.ICatalogueService;
import es.uclm.sescam.catalogue.api.Modality;
import es.uclm.sescam.catalogue.api.TestTypeDto;
import es.uclm.sescam.common.api.DomainException;
import es.uclm.sescam.common.api.ForbiddenOperationException;
import es.uclm.sescam.common.api.NotFoundException;
import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.common.api.UserRef;
import es.uclm.sescam.configuration.api.AppointmentPolicyDto;
import es.uclm.sescam.configuration.api.IConfigurationService;
import es.uclm.sescam.configuration.api.OpeningHoursDto;
import es.uclm.sescam.notification.api.INotificationService;
import es.uclm.sescam.notification.api.NotificationType;
import es.uclm.sescam.patient.api.IPatientService;
import es.uclm.sescam.patient.api.PatientDto;
import es.uclm.sescam.patient.api.Sex;
import es.uclm.sescam.request.api.IRequestService;
import es.uclm.sescam.request.api.InvalidRequestException;
import es.uclm.sescam.request.api.RequestDto;
import es.uclm.sescam.request.api.RequestStatus;
import es.uclm.sescam.scheduling.api.AppointmentChangeRejectedException;
import es.uclm.sescam.scheduling.api.AppointmentStatus;
import es.uclm.sescam.scheduling.api.BookingRejectedException;
import es.uclm.sescam.scheduling.api.ChangeRequestStatus;
import es.uclm.sescam.scheduling.application.AdmissionsAppointmentService;
import es.uclm.sescam.scheduling.application.BookingRules;
import es.uclm.sescam.scheduling.application.PatientAppointmentService;
import es.uclm.sescam.scheduling.application.SchedulingService;
import es.uclm.sescam.scheduling.domain.Appointment;
import es.uclm.sescam.scheduling.domain.AppointmentChangeRequest;
import es.uclm.sescam.scheduling.domain.Slot;
import es.uclm.sescam.scheduling.infrastructure.AppointmentChangeRequestRepository;
import es.uclm.sescam.scheduling.infrastructure.AppointmentRepository;
import es.uclm.sescam.scheduling.web.AdmissionsAppointmentsController;
import es.uclm.sescam.scheduling.web.PatientAppointmentsController;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.fail;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * CU-26 for admissions (test cases S1–S11, W1–W4, I1 and R1–R17 of #139). H2, the real repositories and the real
 * {@link BookingRules};
 * the other modules are mocked. The advice mirrors the mapping of {@code radio-app} so that HTTP statuses are asserted.
 */
@SpringBootTest(classes = AdmissionsAppointmentsTest.TestApplication.class, properties = {
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.jpa.open-in-view=false"
})
@AutoConfigureMockMvc
class AdmissionsAppointmentsTest {

    private static final String ADMISSIONS = "DEMO-ADMISSIONS-01";
    private static final String PATIENT = "DEMO-PATIENT-001";
    private static final String OTHER = "DEMO-PATIENT-002";
    private static final String ROOT = "/api/appointments/admissions";
    private static final long REQUEST_ID = 101;
    private static final Instant NOW = Instant.parse("2026-12-03T08:00:00Z");
    private static final LocalDateTime HOSPITAL_NOW = LocalDateTime.parse("2026-12-03T09:00:00");
    private static final UserRef ACTOR = new UserRef(ADMISSIONS, ADMISSIONS, Role.ADMISSIONS);
    private static final LocalDateTime MONDAY_10_30 = LocalDateTime.parse("2026-12-07T10:30:00");

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EnableMethodSecurity
    @EntityScan(basePackageClasses = Appointment.class)
    @EnableJpaRepositories(basePackageClasses = AppointmentRepository.class)
    @Import({AdmissionsAppointmentService.class, AdmissionsAppointmentsController.class, BookingRules.class,
        SchedulingService.class, PatientAppointmentService.class, PatientAppointmentsController.class,
        ErrorAdvice.class})
    static class TestApplication {

        @Bean
        Clock fixedClock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }

    @Autowired private MockMvc mvc;
    @Autowired private AppointmentRepository appointments;
    @Autowired private AppointmentChangeRequestRepository changes;
    @Autowired private AdmissionsAppointmentService service;
    @MockitoBean private IAuditService audit;
    @MockitoBean private IRequestService requests;
    @MockitoBean private INotificationService notifications;
    @MockitoBean private ICatalogueService catalogue;
    @MockitoBean private IConfigurationService configuration;
    @MockitoBean private IPatientService patients;
    @Autowired private SchedulingService booking;

    @BeforeEach
    void resetAppointments() {
        changes.deleteAll();
        appointments.deleteAll();
        when(requests.findById(REQUEST_ID)).thenReturn(Optional.of(request(RequestStatus.SCHEDULED)));
        when(configuration.getAppointmentPolicy()).thenReturn(new AppointmentPolicyDto(1, 60, 24));
        when(configuration.getRoomSchedule(eq("RX-1"), any(LocalDate.class))).thenReturn(Arrays.stream(
                DayOfWeek.values()).map(day -> new OpeningHoursDto(day, LocalTime.of(8, 0), LocalTime.of(20, 0)))
                .toList());
        when(catalogue.findTestType("RX-THORAX")).thenReturn(Optional.of(new TestTypeDto("RX-THORAX", "Chest X-ray",
                Modality.XRAY, "RX-1", 15, "", false, false, "", false, true)));
    }

    @Test
    void waitingListPreservesRequestPriorityAndShowsWholeWaitingDays() throws Exception {
        RequestDto urgent = waitingRequest(104, "RX-THORAX", "URGENT", NOW.minusSeconds(23 * 3600));
        RequestDto oldest = waitingRequest(102, "RX-THORAX", "ROUTINE", NOW.minusSeconds(49 * 3600));
        RequestDto tied = waitingRequest(103, "RX-THORAX", "ROUTINE", oldest.createdAt());
        when(requests.getPendingForScheduling()).thenReturn(List.of(urgent, oldest, tied));

        mvc.perform(get(ROOT + "/waiting-list").with(admissions()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].request.id").value(104))
                .andExpect(jsonPath("$[0].waitingDays").value(0))
                .andExpect(jsonPath("$[1].request.id").value(102))
                .andExpect(jsonPath("$[1].waitingDays").value(2))
                .andExpect(jsonPath("$[2].request.id").value(103));
    }

    @Test
    void proposalsUseFirstCompatibleRequestAndDisappearWhenSlotIsTaken() throws Exception {
        Appointment released = book(PATIENT, 48);
        released.cancel();
        appointments.saveAndFlush(released);
        RequestDto otherType = waitingRequest(102, "CT", "URGENT", NOW);
        RequestDto firstCompatible = waitingRequest(103, "RX-THORAX", "URGENT", NOW);
        RequestDto nextCompatible = waitingRequest(104, "RX-THORAX", "ROUTINE", NOW);
        when(requests.getPendingForScheduling()).thenReturn(List.of(otherType, firstCompatible, nextCompatible));

        mvc.perform(get(ROOT + "/waiting-list/proposals").with(admissions()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].slot.roomCode").value("RX-1"))
                .andExpect(jsonPath("$[0].testTypeCode").value("RX-THORAX"))
                .andExpect(jsonPath("$[0].proposedRequest.id").value(103));
        verify(audit).record(ACTOR, "READ", resource(released));

        book(OTHER, 48);
        mvc.perform(get(ROOT + "/waiting-list/proposals").with(admissions()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void priorityChangePassesJustificationToRequestModuleAndReturnsUpdatedRequest() throws Exception {
        RequestDto updated = waitingRequest(REQUEST_ID, "RX-THORAX", "URGENT", NOW);
        when(requests.changePriority(REQUEST_ID, "URGENT", "Clinical review")).thenReturn(updated);

        mvc.perform(put(ROOT + "/waiting-list/{id}/priority", REQUEST_ID).with(admissions()).with(csrf())
                        .contentType("application/json")
                        .content("{\"priority\":\"URGENT\",\"justification\":\"Clinical review\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.priority").value("URGENT"));
        verify(requests).changePriority(REQUEST_ID, "URGENT", "Clinical review");
    }

    @Test
    void priorityChangeReturnsConflictWhenRequestWasUpdatedConcurrently() throws Exception {
        when(requests.changePriority(REQUEST_ID, "URGENT", "Clinical review"))
                .thenThrow(new OptimisticLockingFailureException("Stale request version"));

        mvc.perform(put(ROOT + "/waiting-list/{id}/priority", REQUEST_ID).with(admissions()).with(csrf())
                        .contentType("application/json")
                        .content("{\"priority\":\"URGENT\",\"justification\":\"Clinical review\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void priorityChangeReturnsBadRequestWhenRequestModuleRejectsIt() throws Exception {
        when(requests.changePriority(REQUEST_ID, "URGENT", " "))
                .thenThrow(new InvalidRequestException("justification", "The justification is required"));

        mvc.perform(put(ROOT + "/waiting-list/{id}/priority", REQUEST_ID).with(admissions()).with(csrf())
                        .contentType("application/json")
                        .content("{\"priority\":\"URGENT\",\"justification\":\" \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("The justification is required"));
    }

    @Test
    @DisplayName("S1 · the pending change requests come oldest first, with the test type and the current slot")
    void pendingChangeRequestsComeOldestFirst() throws Exception {
        Appointment first = book(PATIENT, 48);
        Appointment second = book(OTHER, 72);
        Appointment closed = book(PATIENT, 96);
        AppointmentChangeRequest newer = change(first, "Mornings only", NOW.minusSeconds(60));
        AppointmentChangeRequest older = change(second, null, NOW.minusSeconds(3600));
        AppointmentChangeRequest done = change(closed, "Any day", NOW.minusSeconds(7200));
        done.close();
        changes.saveAndFlush(done);

        mvc.perform(get(ROOT + "/change-requests").with(admissions()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(older.getId()))
                .andExpect(jsonPath("$[0].patientId").value(OTHER))
                .andExpect(jsonPath("$[0].reason").doesNotExist())
                .andExpect(jsonPath("$[1].id").value(newer.getId()))
                .andExpect(jsonPath("$[1].appointmentId").value(first.getId()))
                .andExpect(jsonPath("$[1].testTypeCode").value("RX-THORAX"))
                .andExpect(jsonPath("$[1].slot.roomCode").value("RX-1"))
                .andExpect(jsonPath("$[1].slot.startsAt").value("2026-12-05T09:00:00"))
                .andExpect(jsonPath("$[1].reason").value("Mornings only"))
                .andExpect(jsonPath("$[1].status").value("PENDING"));
        verify(audit).record(ACTOR, "READ", resource(first));
        verify(audit).record(ACTOR, "READ", resource(second));
    }

    @Test
    @DisplayName("S2 · rejecting a pending request stores the answer, keeps the appointment and notifies the patient")
    void rejectingAPendingRequestNotifiesThePatient() throws Exception {
        Appointment appointment = book(PATIENT, 48);
        AppointmentChangeRequest change = change(appointment, "Afternoons", NOW);

        mvc.perform(reject(change.getId(), "{\"answer\":\" No afternoon slots this month \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"))
                .andExpect(jsonPath("$.answer").value("No afternoon slots this month"));

        AppointmentChangeRequest saved = changes.findById(change.getId()).orElseThrow();
        assertThat(saved.getStatus()).isEqualTo(ChangeRequestStatus.REJECTED);
        assertThat(saved.getAnswer()).isEqualTo("No afternoon slots this month");
        Appointment unchanged = appointments.findById(appointment.getId()).orElseThrow();
        assertThat(unchanged.getStatus()).isEqualTo(AppointmentStatus.BOOKED);
        assertThat(unchanged.getSlot()).isEqualTo(appointment.getSlot());
        verify(notifications).notify(eq(PATIENT), eq(NotificationType.CHANGE_REQUEST_RESOLVED),
                argThat(text -> text.contains("rejected") && text.contains("No afternoon slots this month")));
        verify(audit).recordInCurrentTransaction(ACTOR, "REJECT_CHANGE", resource(appointment));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"answer\":\"   \"}", "{}", ""})
    @DisplayName("S3 · W4 · a rejection without an answer is 400 ANSWER_REQUIRED and changes nothing")
    void aRejectionWithoutAnAnswerIsRejected(String body) throws Exception {
        AppointmentChangeRequest change = change(book(PATIENT, 48), "Afternoons", NOW);

        mvc.perform(reject(change.getId(), body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.reason").value("ANSWER_REQUIRED"));

        assertThat(changes.findById(change.getId()).orElseThrow().getStatus()).isEqualTo(ChangeRequestStatus.PENDING);
        verifyNoInteractions(notifications, audit);
    }

    @Test
    @DisplayName("S4 · a request already rejected or closed cannot be rejected: 400 CHANGE_NOT_PENDING")
    void aResolvedRequestCannotBeRejected() throws Exception {
        AppointmentChangeRequest rejected = change(book(PATIENT, 48), null, NOW);
        rejected.reject("No slots");
        changes.saveAndFlush(rejected);
        AppointmentChangeRequest closed = change(book(OTHER, 72), null, NOW);
        closed.close();
        changes.saveAndFlush(closed);

        for (AppointmentChangeRequest change : new AppointmentChangeRequest[]{rejected, closed}) {
            mvc.perform(reject(change.getId(), "{\"answer\":\"Again\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.reason").value("CHANGE_NOT_PENDING"));
        }
        assertThat(changes.findById(rejected.getId()).orElseThrow().getAnswer()).isEqualTo("No slots");
        verifyNoInteractions(notifications, audit);
    }

    @Test
    @DisplayName("S5 · rejecting or cancelling something that does not exist is 404")
    void unknownIdentifiersAreNotFound() throws Exception {
        mvc.perform(reject(999, "{\"answer\":\"No\"}")).andExpect(status().isNotFound());
        mvc.perform(cancel(999, "")).andExpect(status().isNotFound());
        verifyNoInteractions(notifications, audit);
    }

    @Test
    @DisplayName("S6 · admissions cancels inside the patient's deadline: slot freed, request unscheduled, notified")
    void admissionsCancelsEvenInsideThePatientDeadline() throws Exception {
        Appointment appointment = book(PATIENT, 2);

        mvc.perform(cancel(appointment.getId(), "{\"reason\":\" The CT scanner is under maintenance \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.changeRequest").doesNotExist());

        assertThat(appointments.findById(appointment.getId()).orElseThrow().getStatus())
                .isEqualTo(AppointmentStatus.CANCELLED);
        assertThat(appointments.existsOverlap(appointment.getSlot())).isFalse();
        verify(requests).markUnscheduled(REQUEST_ID);
        verify(notifications).cancelReminder(appointment.getId());
        verify(notifications).notify(eq(PATIENT), eq(NotificationType.APPOINTMENT_CANCELLED),
                argThat(text -> text.contains("03/12/2026 at 11:00")
                        && text.endsWith("Reason: The CT scanner is under maintenance")));
        verify(audit).recordInCurrentTransaction(ACTOR, "CANCEL", resource(appointment));
    }

    @Test
    @DisplayName("S7 · cancelling closes the pending change request of the appointment")
    void cancellingClosesThePendingChange() throws Exception {
        Appointment appointment = book(PATIENT, 48);
        AppointmentChangeRequest change = change(appointment, "Afternoons", NOW);

        mvc.perform(cancel(appointment.getId(), ""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.changeRequest").value("CLOSED"));
        assertThat(changes.findById(change.getId()).orElseThrow().getStatus()).isEqualTo(ChangeRequestStatus.CLOSED);
        verify(notifications).notify(eq(PATIENT), eq(NotificationType.APPOINTMENT_CANCELLED),
                argThat(text -> !text.contains("Reason")));
    }

    @Test
    @DisplayName("S8 · a request that is no longer scheduled is not reopened")
    void aNonScheduledRequestIsNotReopened() throws Exception {
        Appointment appointment = book(PATIENT, 48);
        when(requests.findById(REQUEST_ID)).thenReturn(Optional.of(request(RequestStatus.CANCELLED)));

        mvc.perform(cancel(appointment.getId(), "")).andExpect(status().isOk());

        verify(requests, never()).markUnscheduled(REQUEST_ID);
        verify(notifications).cancelReminder(appointment.getId());
    }

    @Test
    @DisplayName("S9 · a past or cancelled appointment cannot be cancelled and nothing is called")
    void pastOrCancelledAppointmentsCannotBeCancelled() throws Exception {
        Appointment past = book(PATIENT, -1);
        Appointment cancelled = book(PATIENT, 48);
        cancelled.cancel();
        appointments.saveAndFlush(cancelled);

        mvc.perform(cancel(past.getId(), "")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.reason").value("PAST_APPOINTMENT"));
        mvc.perform(cancel(cancelled.getId(), "")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.reason").value("CANCELLED_APPOINTMENT"));
        verify(requests, never()).markUnscheduled(REQUEST_ID);
        verifyNoInteractions(notifications, audit);
    }

    @Test
    @DisplayName("S10 · admissions reads the future, non-cancelled appointments of any patient, audited")
    void admissionsReadsTheAppointmentsOfAnyPatient() throws Exception {
        Appointment later = book(OTHER, 72);
        Appointment earlier = book(OTHER, 24);
        book(OTHER, -1);
        Appointment cancelled = book(OTHER, 30);
        cancelled.cancel();
        appointments.saveAndFlush(cancelled);
        book(PATIENT, 48);
        change(later, null, NOW);

        mvc.perform(get(ROOT).param("patientId", OTHER).with(admissions()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(earlier.getId()))
                .andExpect(jsonPath("$[1].id").value(later.getId()))
                .andExpect(jsonPath("$[1].changeRequest").value("PENDING"));
        verify(audit).record(ACTOR, "READ", "patient/" + OTHER + "/appointment/" + earlier.getId());
        verify(audit).record(ACTOR, "READ", "patient/" + OTHER + "/appointment/" + later.getId());
    }

    @Test
    @WithMockUser(username = PATIENT, roles = "PATIENT")
    @DisplayName("S11 · the service repeats the role check when it is called without the controller")
    void theServiceRepeatsTheRoleCheck() {
        Appointment appointment = book(PATIENT, 48);
        AppointmentChangeRequest change = change(appointment, null, NOW);

        assertThatThrownBy(() -> service.getPatientAppointments(PATIENT))
                .isInstanceOf(ForbiddenOperationException.class);
        assertThatThrownBy(service::getPendingChangeRequests).isInstanceOf(ForbiddenOperationException.class);
        assertThatThrownBy(() -> service.rejectChange(change.getId(), "No"))
                .isInstanceOf(ForbiddenOperationException.class);
        assertThatThrownBy(() -> service.cancel(appointment.getId(), ""))
                .isInstanceOf(ForbiddenOperationException.class);
        assertThatThrownBy(() -> service.reschedule(appointment.getId(), "RX-1", MONDAY_10_30))
                .isInstanceOf(ForbiddenOperationException.class);
        assertThatThrownBy(() -> service.acceptChange(change.getId(), "RX-1", MONDAY_10_30))
                .isInstanceOf(ForbiddenOperationException.class);
        verifyNoInteractions(notifications, audit, requests);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PATIENT", "PHYSICIAN", "ADMINISTRATOR"})
    @DisplayName("W2 · every endpoint is 403 for a role that is not admissions")
    void everyEndpointIsForbiddenForOtherRoles(String role) throws Exception {
        Appointment appointment = book(PATIENT, 48);
        AppointmentChangeRequest change = change(appointment, null, NOW);

        for (MockHttpServletRequestBuilder call : endpoints(appointment, change)) {
            mvc.perform(call.with(user("DEMO-USER").roles(role)).with(csrf())).andExpect(status().isForbidden());
        }
        assertThat(appointments.findById(appointment.getId()).orElseThrow().getStatus())
                .isEqualTo(AppointmentStatus.BOOKED);
        verifyNoInteractions(notifications, audit, requests);
    }

    @Test
    @DisplayName("W3 · every endpoint is 401 without a session")
    void everyEndpointIsUnauthorizedWithoutASession() throws Exception {
        Appointment appointment = book(PATIENT, 48);
        AppointmentChangeRequest change = change(appointment, null, NOW);

        for (MockHttpServletRequestBuilder call : endpoints(appointment, change)) {
            mvc.perform(call.with(csrf())).andExpect(status().isUnauthorized());
        }
        verifyNoInteractions(notifications, audit, requests);
    }

    @Test
    @DisplayName("I1 · two cancellations of the same appointment: the second one is CANCELLED_APPOINTMENT")
    void aSecondCancellationIsRejected() throws Exception {
        Appointment appointment = book(PATIENT, 48);

        mvc.perform(cancel(appointment.getId(), "")).andExpect(status().isOk());
        mvc.perform(cancel(appointment.getId(), "")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.reason").value("CANCELLED_APPOINTMENT"))
                .andExpect(jsonPath("$.message", containsString("cancelled")));

        verify(requests, times(1)).markUnscheduled(REQUEST_ID);
        verify(notifications, times(1)).cancelReminder(appointment.getId());
        verify(notifications, times(1)).notify(eq(PATIENT), eq(NotificationType.APPOINTMENT_CANCELLED), anyString());
    }

    @Test
    @DisplayName("R1 · rescheduling moves a confirmed appointment, frees the old slot and replaces the reminder")
    void reschedulingMovesTheAppointment() throws Exception {
        Appointment appointment = book(PATIENT, 48);
        appointment.confirm();
        appointments.saveAndFlush(appointment);
        Slot old = appointment.getSlot();

        mvc.perform(reschedule(appointment.getId(), "RX-1", MONDAY_10_30))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("BOOKED"))
                .andExpect(jsonPath("$.slot.startsAt").value("2026-12-07T10:30:00"))
                .andExpect(jsonPath("$.slot.endsAt").value("2026-12-07T10:45:00"))
                .andExpect(jsonPath("$.bookedAt").value(NOW.toString()));

        Appointment moved = appointments.findById(appointment.getId()).orElseThrow();
        assertThat(moved.getStatus()).isEqualTo(AppointmentStatus.BOOKED);
        assertThat(moved.getSlot()).isEqualTo(new Slot("RX-1", MONDAY_10_30, MONDAY_10_30.plusMinutes(15)));
        assertThat(appointments.existsOverlap(old)).isFalse();
        verify(notifications).scheduleReminder(appointment.getId(), PATIENT, "RX-THORAX", MONDAY_10_30);
        verify(notifications).notify(eq(PATIENT), eq(NotificationType.APPOINTMENT_RESCHEDULED),
                argThat(text -> text.contains("Chest X-ray") && text.contains("07/12/2026 at 10:30")));
        verify(audit).recordInCurrentTransaction(ACTOR, "RESCHEDULE", resource(appointment));
        verify(requests, never()).markScheduled(anyLong());
        verify(requests, never()).markUnscheduled(anyLong());
    }

    @Test
    @DisplayName("R2 · a new slot that overlaps only the appointment itself is allowed")
    void aMoveMayOverlapItsOwnSlot() throws Exception {
        LocalDateTime start = HOSPITAL_NOW.plusHours(48);
        Appointment appointment = appointments.saveAndFlush(Appointment.book(REQUEST_ID, PATIENT, "RX-THORAX",
                new Slot("RX-1", start, start.plusMinutes(30)), NOW));

        mvc.perform(reschedule(appointment.getId(), "RX-1", start.plusMinutes(15)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.slot.startsAt").value("2026-12-05T09:15:00"));
    }

    @Test
    @DisplayName("R3 · a slot taken by another appointment is 400 SLOT_TAKEN and nothing changes")
    void aTakenSlotIsRejected() throws Exception {
        Appointment appointment = book(PATIENT, 48);
        appointments.saveAndFlush(Appointment.book(202, OTHER, "RX-THORAX",
                new Slot("RX-1", MONDAY_10_30, MONDAY_10_30.plusMinutes(15)), NOW));

        mvc.perform(reschedule(appointment.getId(), "RX-1", MONDAY_10_30))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.reason").value("SLOT_TAKEN"));
        assertThat(appointments.findById(appointment.getId()).orElseThrow().getSlot()).isEqualTo(appointment.getSlot());
        verifyNoInteractions(notifications, audit);
    }

    @Test
    @DisplayName("R4 · the rules of CU-13 apply: compatible room, opening hours and booking window")
    void theBookingRulesApply() throws Exception {
        Appointment appointment = book(PATIENT, 48);

        mvc.perform(reschedule(appointment.getId(), "US-1", MONDAY_10_30))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.reason").value("ROOM_NOT_COMPATIBLE"));
        mvc.perform(reschedule(appointment.getId(), "RX-1", LocalDateTime.parse("2026-12-07T20:00:00")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.reason").value("OUTSIDE_OPENING_HOURS"));
        mvc.perform(reschedule(appointment.getId(), "RX-1", HOSPITAL_NOW.plusMinutes(30)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.reason").value("OUTSIDE_BOOKING_WINDOW"));
        assertThat(appointments.findById(appointment.getId()).orElseThrow().getSlot()).isEqualTo(appointment.getSlot());
        verifyNoInteractions(notifications, audit);
    }

    @Test
    @DisplayName("R5 · a past or cancelled appointment cannot be rescheduled")
    void pastOrCancelledAppointmentsCannotBeRescheduled() throws Exception {
        Appointment past = book(PATIENT, -1);
        Appointment cancelled = book(OTHER, 48);
        cancelled.cancel();
        appointments.saveAndFlush(cancelled);

        mvc.perform(reschedule(past.getId(), "RX-1", MONDAY_10_30))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.reason").value("PAST_APPOINTMENT"));
        mvc.perform(reschedule(cancelled.getId(), "RX-1", MONDAY_10_30))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.reason").value("CANCELLED_APPOINTMENT"));
        verifyNoInteractions(notifications, audit);
    }

    @Test
    @DisplayName("R6 · rescheduling closes the pending change request of the appointment")
    void reschedulingClosesThePendingChange() throws Exception {
        Appointment appointment = book(PATIENT, 48);
        AppointmentChangeRequest change = change(appointment, "Mondays", NOW);

        mvc.perform(reschedule(appointment.getId(), "RX-1", MONDAY_10_30))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.changeRequest").value("CLOSED"));
        assertThat(changes.findById(change.getId()).orElseThrow().getStatus()).isEqualTo(ChangeRequestStatus.CLOSED);
    }

    @Test
    @DisplayName("R7 · accepting a pending change moves the appointment and the request becomes ACCEPTED")
    void acceptingAChangeMovesTheAppointment() throws Exception {
        Appointment appointment = book(PATIENT, 48);
        AppointmentChangeRequest change = change(appointment, "Mondays", NOW);

        mvc.perform(accept(change.getId(), "RX-1", MONDAY_10_30))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(appointment.getId()))
                .andExpect(jsonPath("$.slot.startsAt").value("2026-12-07T10:30:00"))
                .andExpect(jsonPath("$.changeRequest").value("ACCEPTED"));

        assertThat(changes.findById(change.getId()).orElseThrow().getStatus())
                .isEqualTo(ChangeRequestStatus.ACCEPTED);
        assertThat(appointments.findById(appointment.getId()).orElseThrow().getSlot().startsAt())
                .isEqualTo(MONDAY_10_30);
        verify(notifications).scheduleReminder(appointment.getId(), PATIENT, "RX-THORAX", MONDAY_10_30);
        verify(notifications).notify(eq(PATIENT), eq(NotificationType.CHANGE_REQUEST_RESOLVED),
                argThat(text -> text.contains("accepted") && text.contains("07/12/2026 at 10:30")));
        verify(audit).recordInCurrentTransaction(ACTOR, "ACCEPT_CHANGE", resource(appointment));
    }

    @Test
    @DisplayName("R8 · a change that is not pending, a started appointment or a broken rule leave the request pending")
    void acceptingFailsWithoutChanges() throws Exception {
        AppointmentChangeRequest rejected = change(book(PATIENT, 48), null, NOW);
        rejected.reject("No slots");
        changes.saveAndFlush(rejected);
        AppointmentChangeRequest started = change(book(PATIENT, -1), null, NOW);
        AppointmentChangeRequest taken = change(book(OTHER, 72), null, NOW);
        appointments.saveAndFlush(Appointment.book(202, PATIENT, "RX-THORAX",
                new Slot("RX-1", MONDAY_10_30, MONDAY_10_30.plusMinutes(15)), NOW));

        mvc.perform(accept(rejected.getId(), "RX-1", LocalDateTime.parse("2026-12-07T11:00:00")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.reason").value("CHANGE_NOT_PENDING"));
        mvc.perform(accept(started.getId(), "RX-1", LocalDateTime.parse("2026-12-07T11:00:00")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.reason").value("PAST_APPOINTMENT"));
        mvc.perform(accept(taken.getId(), "RX-1", MONDAY_10_30))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.reason").value("SLOT_TAKEN"));

        assertThat(changes.findById(started.getId()).orElseThrow().getStatus()).isEqualTo(ChangeRequestStatus.PENDING);
        assertThat(changes.findById(taken.getId()).orElseThrow().getStatus()).isEqualTo(ChangeRequestStatus.PENDING);
        verifyNoInteractions(notifications, audit);
    }

    @Test
    @DisplayName("R9 · unknown identifiers are 404 and a missing room or start is 400")
    void unknownIdentifiersAndMissingSlots() throws Exception {
        Appointment appointment = book(PATIENT, 48);
        AppointmentChangeRequest change = change(appointment, null, NOW);

        mvc.perform(reschedule(999, "RX-1", MONDAY_10_30)).andExpect(status().isNotFound());
        mvc.perform(accept(999, "RX-1", MONDAY_10_30)).andExpect(status().isNotFound());
        for (String body : new String[]{"{\"startsAt\":\"2026-12-07T10:30:00\"}", "{\"roomCode\":\"RX-1\"}", ""}) {
            MockHttpServletRequestBuilder move = post(ROOT + "/{id}/reschedule", appointment.getId())
                    .with(admissions()).with(csrf());
            MockHttpServletRequestBuilder acceptance = post(ROOT + "/change-requests/{id}/accept", change.getId())
                    .with(admissions()).with(csrf());
            if (!body.isEmpty()) {
                move.contentType("application/json").content(body);
                acceptance.contentType("application/json").content(body);
            }
            mvc.perform(move).andExpect(status().isBadRequest());
            mvc.perform(acceptance).andExpect(status().isBadRequest());
        }
        verifyNoInteractions(notifications, audit);
    }

    @Test
    @DisplayName("R10 · a cancellation and a move of the same appointment at once: if the cancellation wins, the move is "
            + "CANCELLED_APPOINTMENT")
    void aMoveWaitingForACancellationSeesItCancelled() throws Exception {
        Appointment appointment = book(PATIENT, 48);
        CountDownLatch cancellationHoldsTheRow = new CountDownLatch(1);
        CountDownLatch commitCancellation = new CountDownLatch(1);
        pauseBeforeCommit(NotificationType.APPOINTMENT_CANCELLED, cancellationHoldsTheRow, commitCancellation);

        ResultActions[] results = race(cancel(appointment.getId(), "{\"reason\":\"Room out of service\"}"),
                cancellationHoldsTheRow, commitCancellation, reschedule(appointment.getId(), "RX-1", MONDAY_10_30));

        results[0].andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        results[1].andExpect(status().isBadRequest()).andExpect(jsonPath("$.reason").value("CANCELLED_APPOINTMENT"));
        Appointment stored = appointments.findById(appointment.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(AppointmentStatus.CANCELLED);
        assertThat(stored.getSlot()).isEqualTo(appointment.getSlot());
        verify(notifications, never()).scheduleReminder(anyLong(), anyString(), anyString(), any());
        verify(notifications, never()).notify(anyString(), eq(NotificationType.APPOINTMENT_RESCHEDULED), anyString());
        verify(audit, never()).recordInCurrentTransaction(any(), eq("RESCHEDULE"), anyString());
    }

    @Test
    @DisplayName("R11 · a booking and a move to the same slot at the same time: only one of them wins")
    void aBookingAndAMoveShareTheLocks() throws Exception {
        Appointment appointment = book(PATIENT, 48);
        long otherRequest = 202;
        when(requests.findById(otherRequest)).thenReturn(Optional.of(new RequestDto(otherRequest, OTHER, "RX-THORAX",
                "Fictitious", "Fictitious", "ROUTINE", RequestStatus.PENDING_APPOINTMENT, "DEMO-PHYSICIAN", NOW)));
        when(patients.findById(OTHER)).thenReturn(Optional.of(new PatientDto(OTHER, "Demo patient",
                LocalDate.of(1985, 1, 1), Sex.FEMALE, "", "", true)));

        ExecutorService workers = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<Optional<String>> move = workers.submit(asAdmissions(ready, start,
                    () -> service.reschedule(appointment.getId(), "RX-1", MONDAY_10_30)));
            Future<Optional<String>> newBooking = workers.submit(asAdmissions(ready, start,
                    () -> booking.book(otherRequest, "RX-1", MONDAY_10_30)));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();

            assertThat(List.of(move.get(15, TimeUnit.SECONDS), newBooking.get(15, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(Optional.empty(), Optional.of("SLOT_TAKEN"));
            assertThat(appointments.existsOverlapExcluding(new Slot("RX-1", MONDAY_10_30,
                    MONDAY_10_30.plusMinutes(15)), -1)).isTrue();
            assertThat(appointments.findAll().stream().filter(a -> a.getSlot().startsAt().equals(MONDAY_10_30)))
                    .hasSize(1);
        } finally {
            workers.shutdownNow();
        }
    }

    @Test
    @DisplayName("R12 · if the notice fails, the move is rolled back and the change stays pending")
    void aFailedNoticeRollsBackTheMove() throws Exception {
        Appointment appointment = book(PATIENT, 48);
        AppointmentChangeRequest change = change(appointment, null, NOW);
        doThrow(new IllegalStateException("simulated notification failure")).when(notifications)
                .notify(eq(PATIENT), eq(NotificationType.CHANGE_REQUEST_RESOLVED), anyString());

        assertThatThrownBy(() -> mvc.perform(accept(change.getId(), "RX-1", MONDAY_10_30)))
                .hasRootCauseMessage("simulated notification failure");

        assertThat(appointments.findById(appointment.getId()).orElseThrow().getSlot()).isEqualTo(appointment.getSlot());
        assertThat(changes.findById(change.getId()).orElseThrow().getStatus()).isEqualTo(ChangeRequestStatus.PENDING);
        verify(audit, never()).recordInCurrentTransaction(any(), eq("ACCEPT_CHANGE"), anyString());
    }

    @Test
    @DisplayName("R13 · a rejection and an acceptance of the same change at once: if the rejection wins, the acceptance "
            + "is CHANGE_NOT_PENDING")
    void anAcceptanceWaitingForARejectionSeesItRejected() throws Exception {
        Appointment appointment = book(PATIENT, 48);
        AppointmentChangeRequest change = change(appointment, "Afternoons", NOW);
        CountDownLatch rejectionHoldsTheRow = new CountDownLatch(1);
        CountDownLatch commitRejection = new CountDownLatch(1);
        pauseBeforeCommit(NotificationType.CHANGE_REQUEST_RESOLVED, rejectionHoldsTheRow, commitRejection);

        ResultActions[] results = race(reject(change.getId(), "{\"answer\":\"No afternoon slots\"}"),
                rejectionHoldsTheRow, commitRejection, accept(change.getId(), "RX-1", MONDAY_10_30));

        results[0].andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED"));
        results[1].andExpect(status().isBadRequest()).andExpect(jsonPath("$.reason").value("CHANGE_NOT_PENDING"));
        assertThat(changes.findById(change.getId()).orElseThrow().getStatus()).isEqualTo(ChangeRequestStatus.REJECTED);
        assertThat(appointments.findById(appointment.getId()).orElseThrow().getSlot())
                .isEqualTo(appointment.getSlot());
        verify(notifications, never()).scheduleReminder(anyLong(), anyString(), anyString(), any());
        verify(audit, never()).recordInCurrentTransaction(any(), eq("ACCEPT_CHANGE"), anyString());
    }

    @Test
    @DisplayName("R14 · a rejection and a cancellation of the same appointment at once: if the rejection wins, the "
            + "cancellation keeps the answer and does not close the change")
    void aCancellationWaitingForARejectionKeepsIt() throws Exception {
        Appointment appointment = book(PATIENT, 48);
        AppointmentChangeRequest change = change(appointment, "Afternoons", NOW);
        CountDownLatch rejectionHoldsTheRows = new CountDownLatch(1);
        CountDownLatch commitRejection = new CountDownLatch(1);
        pauseBeforeCommit(NotificationType.CHANGE_REQUEST_RESOLVED, rejectionHoldsTheRows, commitRejection);

        ResultActions[] results = race(reject(change.getId(), "{\"answer\":\"No afternoon slots\"}"),
                rejectionHoldsTheRows, commitRejection, cancel(appointment.getId(), ""));

        results[0].andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED"));
        results[1].andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.changeRequest").value("REJECTED"));
        AppointmentChangeRequest stored = changes.findById(change.getId()).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(ChangeRequestStatus.REJECTED);
        assertThat(stored.getAnswer()).isEqualTo("No afternoon slots");
        assertThat(appointments.findById(appointment.getId()).orElseThrow().getStatus())
                .isEqualTo(AppointmentStatus.CANCELLED);
    }

    @Test
    @DisplayName("R15 · a cancellation and a rejection of the same appointment at once: if the cancellation wins, the "
            + "rejection is CHANGE_NOT_PENDING")
    void aRejectionWaitingForACancellationSeesTheChangeClosed() throws Exception {
        Appointment appointment = book(PATIENT, 48);
        AppointmentChangeRequest change = change(appointment, "Afternoons", NOW);
        CountDownLatch cancellationHoldsTheRow = new CountDownLatch(1);
        CountDownLatch commitCancellation = new CountDownLatch(1);
        pauseBeforeCommit(NotificationType.APPOINTMENT_CANCELLED, cancellationHoldsTheRow, commitCancellation);

        ResultActions[] results = race(cancel(appointment.getId(), ""), cancellationHoldsTheRow, commitCancellation,
                reject(change.getId(), "{\"answer\":\"No afternoon slots\"}"));

        results[0].andExpect(status().isOk()).andExpect(jsonPath("$.changeRequest").value("CLOSED"));
        results[1].andExpect(status().isBadRequest()).andExpect(jsonPath("$.reason").value("CHANGE_NOT_PENDING"));
        assertThat(changes.findById(change.getId()).orElseThrow().getStatus()).isEqualTo(ChangeRequestStatus.CLOSED);
        verify(notifications, never()).notify(anyString(), eq(NotificationType.CHANGE_REQUEST_RESOLVED), anyString());
        verify(audit, never()).recordInCurrentTransaction(any(), eq("REJECT_CHANGE"), anyString());
    }

    @Test
    @DisplayName("R16 · a rejection and a reschedule of the same appointment at once: if the rejection wins, the "
            + "appointment is moved and the change stays rejected")
    void aMoveWaitingForARejectionKeepsIt() throws Exception {
        Appointment appointment = book(PATIENT, 48);
        AppointmentChangeRequest change = change(appointment, "Afternoons", NOW);
        CountDownLatch rejectionHoldsTheRows = new CountDownLatch(1);
        CountDownLatch commitRejection = new CountDownLatch(1);
        pauseBeforeCommit(NotificationType.CHANGE_REQUEST_RESOLVED, rejectionHoldsTheRows, commitRejection);

        ResultActions[] results = race(reject(change.getId(), "{\"answer\":\"No afternoon slots\"}"),
                rejectionHoldsTheRows, commitRejection, reschedule(appointment.getId(), "RX-1", MONDAY_10_30));

        results[0].andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED"));
        results[1].andExpect(status().isOk()).andExpect(jsonPath("$.slot.startsAt").value("2026-12-07T10:30:00"))
                .andExpect(jsonPath("$.changeRequest").value("REJECTED"));
        assertThat(changes.findById(change.getId()).orElseThrow().getStatus()).isEqualTo(ChangeRequestStatus.REJECTED);
        assertThat(appointments.findById(appointment.getId()).orElseThrow().getSlot().startsAt())
                .isEqualTo(MONDAY_10_30);
    }

    @Test
    @DisplayName("R17 · a rejection and a cancellation by the patient (CU-01) at once: if the rejection wins, the "
            + "patient's cancellation keeps it")
    void aPatientCancellationWaitingForARejectionKeepsIt() throws Exception {
        Appointment appointment = book(PATIENT, 48);
        AppointmentChangeRequest change = change(appointment, "Afternoons", NOW);
        CountDownLatch rejectionHoldsTheRows = new CountDownLatch(1);
        CountDownLatch commitRejection = new CountDownLatch(1);
        pauseBeforeCommit(NotificationType.CHANGE_REQUEST_RESOLVED, rejectionHoldsTheRows, commitRejection);

        ResultActions[] results = race(reject(change.getId(), "{\"answer\":\"No afternoon slots\"}"),
                rejectionHoldsTheRows, commitRejection, post("/api/appointments/{id}/cancel", appointment.getId())
                        .with(user(PATIENT).roles("PATIENT")).with(csrf()));

        results[0].andExpect(status().isOk());
        results[1].andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        assertThat(changes.findById(change.getId()).orElseThrow().getStatus()).isEqualTo(ChangeRequestStatus.REJECTED);
    }

    /**
     * Makes the first notice of a type wait, inside its transaction and with its row locked, until {@code commit} is
     * opened.
     */
    private void pauseBeforeCommit(NotificationType type, CountDownLatch holdsTheRow, CountDownLatch commit) {
        doAnswer(invocation -> {
            holdsTheRow.countDown();
            assertThat(commit.await(15, TimeUnit.SECONDS)).isTrue();
            return null;
        }).when(notifications).notify(eq(PATIENT), eq(type), anyString());
    }

    /**
     * Sends {@code winner} until it holds its row lock, then {@code loser} until it waits for that lock in a
     * {@code findForUpdate}, and only then lets the winner commit. Returns both results, the winner's first.
     */
    private ResultActions[] race(MockHttpServletRequestBuilder winner, CountDownLatch winnerHoldsTheRow,
            CountDownLatch commitWinner, MockHttpServletRequestBuilder loser) throws Exception {
        ExecutorService workers = Executors.newFixedThreadPool(2);
        AtomicReference<Thread> loserThread = new AtomicReference<>();
        try {
            Future<ResultActions> first = workers.submit(() -> mvc.perform(winner));
            assertThat(winnerHoldsTheRow.await(5, TimeUnit.SECONDS)).isTrue();
            Future<ResultActions> second = workers.submit(() -> {
                loserThread.set(Thread.currentThread());
                return mvc.perform(loser);
            });
            awaitRowLockWait(loserThread, second);
            commitWinner.countDown();
            return new ResultActions[]{first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)};
        } finally {
            commitWinner.countDown();
            workers.shutdownNow();
        }
    }

    private static void awaitRowLockWait(AtomicReference<Thread> thread, Future<?> task) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline && !task.isDone()) {
            Thread waiting = thread.get();
            if (waiting != null && (waiting.getState() == Thread.State.WAITING
                    || waiting.getState() == Thread.State.TIMED_WAITING)
                    && Arrays.stream(waiting.getStackTrace())
                            .anyMatch(frame -> frame.getMethodName().equals("findForUpdate"))) {
                return;
            }
            Thread.sleep(10);
        }
        fail("The second operation never waited for the row lock of the first one");
    }

    /** Runs an operation as admissions in a worker thread; empty if it succeeds, the reason if it is rejected. */
    private static Callable<Optional<String>> asAdmissions(CountDownLatch ready, CountDownLatch start,
            Runnable operation) {
        return () -> {
            SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(ADMISSIONS,
                    "n/a", List.of(new SimpleGrantedAuthority("ROLE_ADMISSIONS"))));
            try {
                ready.countDown();
                start.await();
                operation.run();
                return Optional.empty();
            } catch (BookingRejectedException rejected) {
                return Optional.of(rejected.reason().name());
            } finally {
                SecurityContextHolder.clearContext();
            }
        };
    }

    private static MockHttpServletRequestBuilder reschedule(long id, String roomCode, LocalDateTime startsAt) {
        return post(ROOT + "/{id}/reschedule", id).with(admissions()).with(csrf())
                .contentType("application/json").content(slotJson(roomCode, startsAt));
    }

    private static MockHttpServletRequestBuilder accept(long id, String roomCode, LocalDateTime startsAt) {
        return post(ROOT + "/change-requests/{id}/accept", id).with(admissions()).with(csrf())
                .contentType("application/json").content(slotJson(roomCode, startsAt));
    }

    private static String slotJson(String roomCode, LocalDateTime startsAt) {
        return "{\"roomCode\":\"" + roomCode + "\",\"startsAt\":\"" + startsAt + "\"}";
    }

    private Appointment book(String patientId, long hoursFromNow) {
        LocalDateTime start = HOSPITAL_NOW.plusHours(hoursFromNow);
        return appointments.saveAndFlush(Appointment.book(REQUEST_ID, patientId, "RX-THORAX",
                new Slot("RX-1", start, start.plusMinutes(15)), NOW));
    }

    private AppointmentChangeRequest change(Appointment appointment, String reason, Instant requestedAt) {
        return changes.saveAndFlush(new AppointmentChangeRequest(appointment, reason, requestedAt));
    }

    private static MockHttpServletRequestBuilder[] endpoints(Appointment appointment, AppointmentChangeRequest change) {
        return new MockHttpServletRequestBuilder[]{
            get(ROOT).param("patientId", PATIENT),
            get(ROOT + "/change-requests"),
            get(ROOT + "/waiting-list"),
            get(ROOT + "/waiting-list/proposals"),
            put(ROOT + "/waiting-list/{id}/priority", REQUEST_ID).contentType("application/json")
                    .content("{\"priority\":\"URGENT\",\"justification\":\"Clinical review\"}"),
            post(ROOT + "/change-requests/{id}/reject", change.getId()).contentType("application/json")
                    .content("{\"answer\":\"No\"}"),
            post(ROOT + "/{id}/cancel", appointment.getId()),
            post(ROOT + "/{id}/reschedule", appointment.getId()).contentType("application/json")
                    .content(slotJson("RX-1", MONDAY_10_30)),
            post(ROOT + "/change-requests/{id}/accept", change.getId()).contentType("application/json")
                    .content(slotJson("RX-1", MONDAY_10_30))
        };
    }

    private static MockHttpServletRequestBuilder reject(long id, String body) {
        MockHttpServletRequestBuilder call = post(ROOT + "/change-requests/{id}/reject", id).with(admissions())
                .with(csrf());
        return body.isEmpty() ? call : call.contentType("application/json").content(body);
    }

    private static MockHttpServletRequestBuilder cancel(long id, String body) {
        MockHttpServletRequestBuilder call = post(ROOT + "/{id}/cancel", id).with(admissions()).with(csrf());
        return body.isEmpty() ? call : call.contentType("application/json").content(body);
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor admissions() {
        return user(ADMISSIONS).roles("ADMISSIONS");
    }

    private static RequestDto request(RequestStatus status) {
        return new RequestDto(REQUEST_ID, PATIENT, "RX-THORAX", "Fictitious", "Fictitious", "ROUTINE",
                status, "DEMO-PHYSICIAN", NOW);
    }

    private static RequestDto waitingRequest(long id, String testType, String priority, Instant createdAt) {
        return new RequestDto(id, PATIENT, testType, "Fictitious", "Fictitious", priority,
                RequestStatus.PENDING_APPOINTMENT, "DEMO-PHYSICIAN", createdAt);
    }

    private static String resource(Appointment appointment) {
        return "patient/" + appointment.getPatientId() + "/appointment/" + appointment.getId();
    }

    /** Mirror of {@code radio-app}'s advice, plus the reason of a rejected change so it can be asserted. */
    @RestControllerAdvice
    static class ErrorAdvice {

        @ExceptionHandler(NotFoundException.class)
        ResponseEntity<Map<String, String>> notFound(NotFoundException exception) {
            return body(HttpStatus.NOT_FOUND, "not_found", exception.getMessage(), null);
        }

        @ExceptionHandler(ForbiddenOperationException.class)
        ResponseEntity<Map<String, String>> forbidden(ForbiddenOperationException exception) {
            return body(HttpStatus.FORBIDDEN, "forbidden", exception.getMessage(), null);
        }

        @ExceptionHandler(BookingRejectedException.class)
        ResponseEntity<Map<String, String>> bookingRejected(BookingRejectedException exception) {
            return body(HttpStatus.BAD_REQUEST, "bad_request", exception.getMessage(), exception.reason().name());
        }

        @ExceptionHandler(AppointmentChangeRejectedException.class)
        ResponseEntity<Map<String, String>> rejected(AppointmentChangeRejectedException exception) {
            return body(HttpStatus.BAD_REQUEST, "bad_request", exception.getMessage(), exception.reason().name());
        }

        @ExceptionHandler(DomainException.class)
        ResponseEntity<Map<String, String>> badRequest(DomainException exception) {
            return body(HttpStatus.BAD_REQUEST, "bad_request", exception.getMessage(), null);
        }

        private static ResponseEntity<Map<String, String>> body(HttpStatus status, String error, String message,
                String reason) {
            Map<String, String> payload = new LinkedHashMap<>();
            payload.put("error", error);
            payload.put("message", message);
            if (reason != null) {
                payload.put("reason", reason);
            }
            return ResponseEntity.status(status).body(payload);
        }
    }
}
