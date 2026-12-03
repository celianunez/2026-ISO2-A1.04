package es.uclm.sescam.scheduling;

import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.common.api.DomainException;
import es.uclm.sescam.common.api.ForbiddenOperationException;
import es.uclm.sescam.common.api.NotFoundException;
import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.common.api.UserRef;
import es.uclm.sescam.notification.api.INotificationService;
import es.uclm.sescam.notification.api.NotificationType;
import es.uclm.sescam.request.api.IRequestService;
import es.uclm.sescam.request.api.RequestDto;
import es.uclm.sescam.request.api.RequestStatus;
import es.uclm.sescam.scheduling.api.AppointmentChangeRejectedException;
import es.uclm.sescam.scheduling.api.AppointmentStatus;
import es.uclm.sescam.scheduling.api.ChangeRequestStatus;
import es.uclm.sescam.scheduling.application.AdmissionsAppointmentService;
import es.uclm.sescam.scheduling.domain.Appointment;
import es.uclm.sescam.scheduling.domain.AppointmentChangeRequest;
import es.uclm.sescam.scheduling.domain.Slot;
import es.uclm.sescam.scheduling.infrastructure.AppointmentChangeRequestRepository;
import es.uclm.sescam.scheduling.infrastructure.AppointmentRepository;
import es.uclm.sescam.scheduling.web.AdmissionsAppointmentsController;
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
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * CU-26 for admissions, without rescheduling (test cases S1–S11, W1–W4, I1 of #139). H2 and the real repositories;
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

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EnableMethodSecurity
    @EntityScan(basePackageClasses = Appointment.class)
    @EnableJpaRepositories(basePackageClasses = AppointmentRepository.class)
    @Import({AdmissionsAppointmentService.class, AdmissionsAppointmentsController.class, ErrorAdvice.class})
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

    @BeforeEach
    void resetAppointments() {
        changes.deleteAll();
        appointments.deleteAll();
        when(requests.findById(REQUEST_ID)).thenReturn(Optional.of(request(RequestStatus.SCHEDULED)));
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
            post(ROOT + "/change-requests/{id}/reject", change.getId()).contentType("application/json")
                    .content("{\"answer\":\"No\"}"),
            post(ROOT + "/{id}/cancel", appointment.getId())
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
