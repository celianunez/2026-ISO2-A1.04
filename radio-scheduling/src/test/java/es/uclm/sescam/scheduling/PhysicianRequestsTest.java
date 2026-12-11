package es.uclm.sescam.scheduling;

import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.common.api.DomainException;
import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.common.api.UserRef;
import es.uclm.sescam.request.api.IRequestService;
import es.uclm.sescam.request.api.InvalidRequestException;
import es.uclm.sescam.request.api.RequestDto;
import es.uclm.sescam.request.api.RequestFilter;
import es.uclm.sescam.request.api.RequestStatus;
import es.uclm.sescam.scheduling.application.AppointmentLookupService;
import es.uclm.sescam.scheduling.application.PhysicianRequestView;
import es.uclm.sescam.scheduling.application.PhysicianRequestsService;
import es.uclm.sescam.scheduling.domain.Appointment;
import es.uclm.sescam.scheduling.domain.Slot;
import es.uclm.sescam.scheduling.infrastructure.AppointmentRepository;
import es.uclm.sescam.scheduling.web.PhysicianRequestsController;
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
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * CU-08 server (#200): the requests of the physician with the appointment of each one. H2 and the real appointment
 * repository and lookups; {@link IRequestService} is a mock, because the rule "only the physician's own requests" (E3,
 * D-47) and the priority check (E1) belong to {@code radio-request} and are tested there ({@code RequestControllerTest}
 * 7, 7b and 7c). The read-only agenda is tested in {@link SchedulingBookingIT}.
 */
@SpringBootTest(classes = PhysicianRequestsTest.TestApplication.class, properties = {
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.jpa.open-in-view=false"
})
@AutoConfigureMockMvc
class PhysicianRequestsTest {

    private static final String ROOT = "/api/appointments/physician/requests";
    private static final String PHYSICIAN = "DEMO-PHYSICIAN-01";
    private static final String PATIENT = "DEMO-PATIENT-001";
    private static final String OTHER_PATIENT = "DEMO-PATIENT-002";
    private static final String TEST_TYPE = "RX-THORAX";
    private static final Instant NOW = Instant.parse("2026-12-03T08:00:00Z");
    private static final LocalDateTime START = LocalDateTime.of(2026, 12, 9, 9, 0);
    private static final UserRef ACTOR = new UserRef(PHYSICIAN, PHYSICIAN, Role.PHYSICIAN);

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EnableMethodSecurity
    @EntityScan(basePackageClasses = Appointment.class)
    @EnableJpaRepositories(basePackageClasses = AppointmentRepository.class)
    @Import({PhysicianRequestsService.class, PhysicianRequestsController.class, AppointmentLookupService.class,
        ErrorAdvice.class})
    static class TestApplication {
    }

    @Autowired private MockMvc mvc;
    @Autowired private AppointmentRepository appointments;
    @Autowired private PhysicianRequestsService service;
    @MockitoBean private IRequestService requests;
    @MockitoBean private IAuditService audit;

    @BeforeEach
    void reset() {
        appointments.deleteAll();
    }

    @Test
    @DisplayName("1 the filters reach radio-request as they are, and the order of its answer is kept")
    void passesTheFiltersAndKeepsTheOrder() throws Exception {
        RequestDto newer = request(2, OTHER_PATIENT, RequestStatus.PENDING_APPOINTMENT, "ROUTINE");
        RequestDto older = request(1, PATIENT, RequestStatus.PENDING_APPOINTMENT, "URGENT");
        RequestFilter filter = new RequestFilter(PATIENT, RequestStatus.PENDING_APPOINTMENT, "urgent");
        when(requests.find(filter)).thenReturn(List.of(newer, older));

        mvc.perform(get(ROOT).param("patientId", PATIENT).param("status", "PENDING_APPOINTMENT")
                        .param("priority", "urgent").with(physician()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].request.id").value(2))
                .andExpect(jsonPath("$[1].request.id").value(1))
                .andExpect(jsonPath("$[1].request.priority").value("URGENT"))
                .andExpect(jsonPath("$[1].request.status").value("PENDING_APPOINTMENT"));

        verify(requests).find(filter);
    }

    @Test
    @DisplayName("2 a scheduled request shows the date and room of its appointment; a pending one shows none")
    void aScheduledRequestCarriesItsAppointment() throws Exception {
        Appointment booked = book(10, START);
        when(requests.find(RequestFilter.all())).thenReturn(List.of(
                request(10, PATIENT, RequestStatus.SCHEDULED, "URGENT"),
                request(11, PATIENT, RequestStatus.PENDING_APPOINTMENT, "URGENT")));

        mvc.perform(get(ROOT).with(physician()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].appointment.roomCode").value("RX-1"))
                .andExpect(jsonPath("$[0].appointment.startsAt").value("2026-12-09T09:00:00"))
                .andExpect(jsonPath("$[0].appointment.endsAt").value("2026-12-09T09:15:00"))
                .andExpect(jsonPath("$[1].appointment").doesNotExist());

        verify(audit).record(ACTOR, "READ", resource(booked));
    }

    @Test
    @DisplayName("2b only the current appointment counts: a cancelled one is not shown")
    @WithMockUser(username = PHYSICIAN, roles = "PHYSICIAN")
    void aCancelledAppointmentIsNotShown() {
        Appointment cancelled = book(10, START);
        cancelled.cancel();
        appointments.saveAndFlush(cancelled);
        Appointment current = book(10, START.plusDays(1));
        Appointment onlyCancelled = book(12, START);
        onlyCancelled.cancel();
        appointments.saveAndFlush(onlyCancelled);
        when(requests.find(RequestFilter.all())).thenReturn(List.of(
                request(10, PATIENT, RequestStatus.SCHEDULED, "URGENT"),
                request(12, PATIENT, RequestStatus.SCHEDULED, "URGENT")));

        List<PhysicianRequestView> found = service.findMyRequests(RequestFilter.all());

        assertThat(found.get(0).appointment().startsAt()).isEqualTo(START.plusDays(1));
        assertThat(found.get(1).appointment()).isNull();
        verify(audit).record(ACTOR, "READ", resource(current));
        verify(audit, never()).record(ACTOR, "READ", resource(cancelled));
    }

    @Test
    @DisplayName("2c requests that are not scheduled do not read the agenda")
    @WithMockUser(username = PHYSICIAN, roles = "PHYSICIAN")
    void onlyScheduledRequestsReadTheAgenda() {
        book(20, START);
        when(requests.find(RequestFilter.all())).thenReturn(List.of(
                request(20, PATIENT, RequestStatus.PERFORMED, "URGENT"),
                request(21, PATIENT, RequestStatus.CANCELLED, "URGENT"),
                request(22, PATIENT, RequestStatus.REPORTED, "URGENT")));

        assertThat(service.findMyRequests(RequestFilter.all())).allSatisfy(view ->
                assertThat(view.appointment()).isNull());
        verifyNoInteractions(audit);
    }

    @Test
    @DisplayName("3 A1: no request matches, so the list is empty")
    void noMatchIsAnEmptyList() throws Exception {
        when(requests.find(any())).thenReturn(List.of());

        mvc.perform(get(ROOT).param("status", "REPORTED").with(physician()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    @DisplayName("4 E1: an unknown status is 400 and radio-request is not called")
    void anUnknownStatusIsRejected() throws Exception {
        mvc.perform(get(ROOT).param("status", "LOST").with(physician()))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(requests);
    }

    @Test
    @DisplayName("4b E1: a priority that radio-request rejects is 400 with its message")
    void anUnknownPriorityIsRejected() throws Exception {
        when(requests.find(new RequestFilter(null, null, "SOON")))
                .thenThrow(new InvalidRequestException("priority", "The priority SOON is not a configured level"));

        mvc.perform(get(ROOT).param("priority", "SOON").with(physician()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("The priority SOON is not a configured level"));
    }

    @Test
    @DisplayName("5 E2: without a session the endpoint is 401")
    void needsASession() throws Exception {
        mvc.perform(get(ROOT)).andExpect(status().isUnauthorized());

        verifyNoInteractions(requests, audit);
    }

    @ParameterizedTest(name = "5b E2: {0} is 403 and nothing is read")
    @ValueSource(strings = {"PATIENT", "ADMISSIONS", "ADMINISTRATOR"})
    void otherRolesAreForbidden(String role) throws Exception {
        mvc.perform(get(ROOT).with(user("someone").roles(role))).andExpect(status().isForbidden());

        verifyNoInteractions(requests, audit);
    }

    @Test
    @DisplayName("5c E2: the service checks the role again")
    @WithMockUser(roles = "ADMISSIONS")
    void theServiceChecksTheRoleAgain() {
        assertThatThrownBy(() -> service.findMyRequests(RequestFilter.all()))
                .isInstanceOf(AccessDeniedException.class);

        verifyNoInteractions(requests, audit);
    }

    private Appointment book(long requestId, LocalDateTime start) {
        return appointments.saveAndFlush(Appointment.book(requestId, PATIENT, TEST_TYPE,
                new Slot("RX-1", start, start.plusMinutes(15)), NOW));
    }

    private static RequestDto request(long id, String patientId, RequestStatus status, String priority) {
        return new RequestDto(id, patientId, TEST_TYPE, "Demo indication", "Demo justification", priority, status,
                PHYSICIAN, NOW.minusSeconds(id));
    }

    private static RequestPostProcessor physician() {
        return user(PHYSICIAN).roles("PHYSICIAN");
    }

    private static String resource(Appointment appointment) {
        return "patient/" + appointment.getPatientId() + "/appointment/" + appointment.getId();
    }

    /** Mirror of {@code radio-app}'s advice for the errors of this endpoint. */
    @RestControllerAdvice
    static class ErrorAdvice {

        @ExceptionHandler(DomainException.class)
        ResponseEntity<Map<String, String>> badRequest(DomainException exception) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Map.of("error", "bad_request", "message", exception.getMessage()));
        }
    }
}
