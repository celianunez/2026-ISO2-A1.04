package es.uclm.sescam.scheduling;

import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.common.api.ForbiddenOperationException;
import es.uclm.sescam.common.api.NotFoundException;
import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.common.api.UserRef;
import es.uclm.sescam.configuration.api.AppointmentPolicyDto;
import es.uclm.sescam.configuration.api.IConfigurationService;
import es.uclm.sescam.notification.api.INotificationService;
import es.uclm.sescam.catalogue.api.ICatalogueService;
import es.uclm.sescam.request.api.IRequestService;
import es.uclm.sescam.request.api.RequestDto;
import es.uclm.sescam.request.api.RequestStatus;
import es.uclm.sescam.scheduling.api.AppointmentChangeRejectedException;
import es.uclm.sescam.scheduling.api.AppointmentDto;
import es.uclm.sescam.scheduling.api.AppointmentStatus;
import es.uclm.sescam.scheduling.api.ChangeRequestStatus;
import es.uclm.sescam.scheduling.application.PatientAppointmentService;
import es.uclm.sescam.scheduling.domain.Appointment;
import es.uclm.sescam.scheduling.domain.Slot;
import es.uclm.sescam.scheduling.infrastructure.AppointmentChangeRequestRepository;
import es.uclm.sescam.scheduling.infrastructure.AppointmentRepository;
import es.uclm.sescam.scheduling.web.PatientAppointmentsController;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(classes = PatientAppointmentsTest.TestApplication.class, properties = {
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.jpa.open-in-view=false"
})
@AutoConfigureMockMvc
class PatientAppointmentsTest {

    private static final String PATIENT = "DEMO-PATIENT-001";
    private static final String OTHER = "DEMO-PATIENT-002";
    private static final String ROOT = "/api/appointments";
    private static final long REQUEST_ID = 101;
    private static final Instant NOW = Instant.parse("2026-12-03T08:00:00Z");
    private static final LocalDateTime HOSPITAL_NOW = LocalDateTime.parse("2026-12-03T09:00:00");
    private static final UserRef ACTOR = new UserRef(PATIENT, PATIENT, Role.PATIENT);

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EnableMethodSecurity
    @EntityScan(basePackages = {"es.uclm.sescam.scheduling.domain", "es.uclm.sescam.notification.domain"})
    @EnableJpaRepositories(basePackages = {"es.uclm.sescam.scheduling.infrastructure",
            "es.uclm.sescam.notification.infrastructure"})
    @ComponentScan(basePackages = {"es.uclm.sescam.notification.application",
            "es.uclm.sescam.notification.infrastructure"})
    @Import({PatientAppointmentService.class, PatientAppointmentsController.class, NotFoundAdvice.class})
    static class TestApplication {

        @Bean
        Clock fixedClock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }

    @Autowired private MockMvc mvc;
    @Autowired private AppointmentRepository appointments;
    @Autowired private AppointmentChangeRequestRepository changes;
    @Autowired private PatientAppointmentService patientService;
    @MockitoBean private IAuditService audit;
    @MockitoBean private IConfigurationService configuration;
    @MockitoBean private IRequestService requests;
    @Autowired private INotificationService notifications;
    @Autowired private JdbcTemplate database;
    @MockitoBean private ICatalogueService catalogue;

    @BeforeEach
    void resetAppointments() {
        database.update("delete from notification");
        database.update("delete from reminder");
        changes.deleteAll();
        appointments.deleteAll();
        when(configuration.getReminderLeadTime()).thenReturn(Duration.ofHours(2));
        when(configuration.getAppointmentPolicy()).thenReturn(new AppointmentPolicyDto(1, 60, 24));
    }

    @Test
    void listsOnlyOwnFutureNonCancelledAppointmentsInStartOrderAndAuditsTheReads() throws Exception {
        Appointment later = book(PATIENT, 72);
        Appointment earlier = book(PATIENT, 48);
        book(OTHER, 24);
        book(PATIENT, -1);
        Appointment cancelled = book(PATIENT, 25);
        cancelled.cancel();
        appointments.saveAndFlush(cancelled);

        mvc.perform(get(ROOT + "/mine").with(user(PATIENT).roles("PATIENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(earlier.getId()))
                .andExpect(jsonPath("$[0].testTypeCode").value("RX-THORAX"))
                .andExpect(jsonPath("$[0].slot.roomCode").value("RX-1"))
                .andExpect(jsonPath("$[0].slot.startsAt").value("2026-12-05T09:00:00"))
                .andExpect(jsonPath("$[1].id").value(later.getId()));
        verify(audit).record(ACTOR, "READ", resource(earlier));
        verify(audit).record(ACTOR, "READ", resource(later));
    }

    @Test
    void confirmationIsIdempotent() throws Exception {
        Appointment appointment = book(PATIENT, 48);
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(action(appointment, "confirm")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("CONFIRMED"));
        }
        assertThat(appointments.findById(appointment.getId()).orElseThrow().getStatus())
                .isEqualTo(AppointmentStatus.CONFIRMED);
        verify(audit, times(1)).recordInCurrentTransaction(ACTOR, "CONFIRM", resource(appointment));
    }

    @Test
    void changeRequestIsVisibleAndCannotBeDuplicated() throws Exception {
        Appointment appointment = book(PATIENT, 48);
        mvc.perform(action(appointment, "request-change").contentType("application/json")
                .content("{\"reason\":\"Preferred date\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.reason").value("Preferred date"));
        mvc.perform(get(ROOT + "/mine").with(user(PATIENT).roles("PATIENT")))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].changeRequest").value("PENDING"));
        assertThatThrownBy(() -> mvc.perform(action(appointment, "request-change")))
                .hasRootCauseInstanceOf(AppointmentChangeRejectedException.class);
        assertThat(changes.count()).isEqualTo(1);
    }

    @Test
    void blankChangeReasonIsOptionalAndCancelledAppointmentsCannotBeChanged() throws Exception {
        Appointment appointment = book(PATIENT, 48);
        mvc.perform(action(appointment, "request-change").contentType("application/json")
                .content("{\"reason\":\"   \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reason").doesNotExist());
        assertThat(changes.findFirstByAppointmentIdOrderByIdDesc(appointment.getId()).orElseThrow().getReason())
                .isNull();

        mvc.perform(action(appointment, "cancel")).andExpect(status().isOk());
        assertThatThrownBy(() -> mvc.perform(action(appointment, "request-change")))
                .hasRootCauseMessage("This appointment is cancelled.");
        assertThat(changes.count()).isEqualTo(1);
    }

    @Test
    void cancellationAtTheDeadlineReleasesTheSlotClosesTheChangeAndUpdatesSideEffects() throws Exception {
        Appointment appointment = book(PATIENT, 24);
        notifications.scheduleReminder(appointment.getId(), PATIENT, "RX-THORAX", appointment.getSlot().startsAt());
        mvc.perform(action(appointment, "request-change")).andExpect(status().isOk());
        when(requests.findById(REQUEST_ID)).thenReturn(Optional.of(request(RequestStatus.SCHEDULED)));

        mvc.perform(action(appointment, "cancel")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.changeRequest").value("CLOSED"));
        assertThat(appointments.existsOverlap(appointment.getSlot())).isFalse();
        assertThat(changes.findFirstByAppointmentIdOrderByIdDesc(appointment.getId()).orElseThrow().getStatus())
                .isEqualTo(ChangeRequestStatus.CLOSED);
        verify(requests).markUnscheduled(REQUEST_ID);
        assertThat(reminderStatus(appointment)).isEqualTo("CANCELLED");
        assertThat(database.queryForList("select type from notification where patient_id = ?", String.class, PATIENT))
                .containsExactly("APPOINTMENT_CANCELLED");
        verify(audit).recordInCurrentTransaction(ACTOR, "CANCEL", resource(appointment));
    }

    @Test
    void cancellationDoesNotReopenANonScheduledRequest() throws Exception {
        Appointment appointment = book(PATIENT, 48);
        when(requests.findById(REQUEST_ID)).thenReturn(Optional.of(request(RequestStatus.CANCELLED)));

        mvc.perform(action(appointment, "cancel")).andExpect(status().isOk());
        verify(requests, never()).markUnscheduled(REQUEST_ID);
    }

    @Test
    void deniedPatientsAndRolesCannotMutateAppointments() throws Exception {
        Appointment own = book(PATIENT, 48);
        Appointment other = book(OTHER, 72);
        for (String endpoint : new String[]{"confirm", "cancel", "request-change"}) {
            mvc.perform(post(ROOT + "/{id}/{action}", own.getId(), endpoint)
                    .with(user("DEMO-PHYSICIAN").roles("PHYSICIAN")).with(csrf()))
                    .andExpect(status().isForbidden());
            assertThatThrownBy(() -> mvc.perform(action(other, endpoint)))
                    .hasRootCauseInstanceOf(ForbiddenOperationException.class);
        }
        mvc.perform(get(ROOT + "/mine").with(user("DEMO-PHYSICIAN").roles("PHYSICIAN")))
                .andExpect(status().isForbidden());
        verifyNoInteractions(audit, requests);
        assertThat(database.queryForObject("select count(*) from notification", Long.class)).isZero();
        assertThat(changes.count()).isZero();
        assertThat(appointments.findById(other.getId()).orElseThrow().getStatus()).isEqualTo(AppointmentStatus.BOOKED);
    }

    @Test
    void unknownAppointmentActionsReturnNotFoundWithoutSideEffects() throws Exception {
        Appointment appointment = book(PATIENT, 48);
        notifications.scheduleReminder(appointment.getId(), PATIENT, "RX-THORAX", appointment.getSlot().startsAt());
        long unknownId = appointment.getId() + 1;

        for (String endpoint : new String[]{"confirm", "cancel", "request-change"}) {
            mvc.perform(post(ROOT + "/{id}/{action}", unknownId, endpoint)
                    .with(user(PATIENT).roles("PATIENT")).with(csrf()))
                    .andExpect(status().isNotFound());
        }

        assertThat(appointments.findAll()).singleElement()
                .satisfies(stored -> {
                    assertThat(stored.getId()).isEqualTo(appointment.getId());
                    assertThat(stored.getStatus()).isEqualTo(AppointmentStatus.BOOKED);
                });
        assertThat(changes.count()).isZero();
        assertThat(reminderStatus(appointment)).isEqualTo("PENDING");
        assertThat(database.queryForObject("select count(*) from notification", Long.class)).isZero();
        verifyNoInteractions(audit, requests);
    }

    @Test
    void everyPatientAppointmentEndpointRequiresASession() throws Exception {
        Appointment appointment = book(PATIENT, 48);

        mvc.perform(get(ROOT + "/mine")).andExpect(status().isUnauthorized());
        for (String endpoint : new String[]{"confirm", "cancel", "request-change"}) {
            mvc.perform(post(ROOT + "/{id}/{action}", appointment.getId(), endpoint).with(csrf()))
                    .andExpect(status().isUnauthorized());
        }

        assertThat(appointments.findById(appointment.getId()).orElseThrow().getStatus())
                .isEqualTo(AppointmentStatus.BOOKED);
        assertThat(changes.count()).isZero();
        assertThat(database.queryForObject("select count(*) from notification", Long.class)).isZero();
        verifyNoInteractions(audit, requests);
    }

    @Test
    void pastAppointmentsAndLateCancellationsHaveNoSideEffects() {
        Appointment past = book(PATIENT, -1);
        Appointment tooLate = book(PATIENT, 23);
        for (String endpoint : new String[]{"confirm", "cancel", "request-change"}) {
            assertThatThrownBy(() -> mvc.perform(action(past, endpoint)))
                    .hasRootCauseMessage("This appointment has already started.");
        }
        assertThatThrownBy(() -> mvc.perform(action(tooLate, "cancel")))
                .hasRootCauseMessage("The cancellation deadline has passed. Contact admissions.");
        assertThat(appointments.findById(tooLate.getId()).orElseThrow().getStatus())
                .isEqualTo(AppointmentStatus.BOOKED);
        verifyNoInteractions(audit, requests);
        assertThat(database.queryForObject("select count(*) from notification", Long.class)).isZero();
    }

    @Test
    void theCompleteListOffersThePastFutureAndCancelledAppointmentsAndAuditsThem() {
        Appointment past = book(PATIENT, -1);
        Appointment future = book(PATIENT, 48);
        Appointment cancelled = book(PATIENT, 25);
        cancelled.cancel();
        appointments.saveAndFlush(cancelled);
        Appointment foreign = book(OTHER, 24);
        signInAsPatient();

        List<AppointmentDto> found = patientService.getPatientAppointmentsInAnyStatus(PATIENT);

        assertThat(found).extracting(AppointmentDto::id).containsExactlyInAnyOrder(past.getId(), future.getId(),
                cancelled.getId());
        assertThat(found).extracting(AppointmentDto::status).contains(AppointmentStatus.CANCELLED);
        verify(audit).record(ACTOR, "READ", resource(past));
        verify(audit).record(ACTOR, "READ", resource(future));
        verify(audit).record(ACTOR, "READ", resource(cancelled));
        verify(audit, never()).record(any(UserRef.class), eq("READ"), eq("patient/" + OTHER + "/appointment/"
                + foreign.getId()));
    }

    @Test
    void theCompleteListDeniesTheAppointmentsOfAnotherPatient() {
        signInAsPatient();

        assertThatThrownBy(() -> patientService.getPatientAppointmentsInAnyStatus(OTHER))
                .isInstanceOf(ForbiddenOperationException.class);
    }

    private void signInAsPatient() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(PATIENT, "n/a",
                AuthorityUtils.createAuthorityList("ROLE_PATIENT")));
    }

    @Test
    void auditFailureRollsBackCancellationAndThePendingChange() throws Exception {
        Appointment appointment = book(PATIENT, 48);
        notifications.scheduleReminder(appointment.getId(), PATIENT, "RX-THORAX", appointment.getSlot().startsAt());
        mvc.perform(action(appointment, "request-change")).andExpect(status().isOk());
        doThrow(new IllegalStateException("simulated audit failure"))
                .when(audit).recordInCurrentTransaction(ACTOR, "CANCEL", resource(appointment));

        assertThatThrownBy(() -> mvc.perform(action(appointment, "cancel")))
                .hasRootCauseMessage("simulated audit failure");
        assertThat(appointments.findById(appointment.getId()).orElseThrow().getStatus())
                .isEqualTo(AppointmentStatus.BOOKED);
        assertThat(changes.findFirstByAppointmentIdOrderByIdDesc(appointment.getId()).orElseThrow().getStatus())
                .isEqualTo(ChangeRequestStatus.PENDING);
        assertThat(reminderStatus(appointment)).isEqualTo("PENDING");
        assertThat(database.queryForObject("select count(*) from notification", Long.class)).isZero();
    }

    private String reminderStatus(Appointment appointment) {
        return database.queryForObject("select status from reminder where appointment_id = ?", String.class,
                appointment.getId());
    }

    private Appointment book(String patientId, long hoursFromNow) {
        LocalDateTime start = HOSPITAL_NOW.plusHours(hoursFromNow);
        return appointments.saveAndFlush(Appointment.book(REQUEST_ID, patientId, "RX-THORAX",
                new Slot("RX-1", start, start.plusMinutes(15)), NOW));
    }

    private static MockHttpServletRequestBuilder action(Appointment appointment, String action) {
        return post(ROOT + "/{id}/{action}", appointment.getId(), action)
                .with(user(PATIENT).roles("PATIENT")).with(csrf());
    }

    private static RequestDto request(RequestStatus status) {
        return new RequestDto(REQUEST_ID, PATIENT, "RX-THORAX", "Fictitious", "Fictitious", "ROUTINE",
                status, "DEMO-PHYSICIAN", NOW);
    }

    private static String resource(Appointment appointment) {
        return "patient/" + PATIENT + "/appointment/" + appointment.getId();
    }

    /** Mirrors the 404 mapping from radio-app, which is not on this module's test classpath. */
    @RestControllerAdvice(assignableTypes = PatientAppointmentsController.class)
    static class NotFoundAdvice {

        @ExceptionHandler(NotFoundException.class)
        @ResponseStatus(HttpStatus.NOT_FOUND)
        void notFound() {
        }
    }
}
