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
import es.uclm.sescam.scheduling.api.AppointmentChangeRejectedException;
import es.uclm.sescam.scheduling.api.AppointmentStatus;
import es.uclm.sescam.scheduling.api.BookingRejectedException;
import es.uclm.sescam.scheduling.api.ReassignmentDto;
import es.uclm.sescam.scheduling.api.WorklistEntryDto;
import es.uclm.sescam.scheduling.api.WorklistFilter;
import es.uclm.sescam.scheduling.application.BookingRules;
import es.uclm.sescam.scheduling.application.DailyWorklistService;
import es.uclm.sescam.scheduling.domain.Appointment;
import es.uclm.sescam.scheduling.domain.Slot;
import es.uclm.sescam.scheduling.infrastructure.AppointmentRepository;
import es.uclm.sescam.scheduling.web.WorklistController;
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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.doAnswer;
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
 * CU-14 server (test cases S1–S16 of #203). H2, the real repositories and the real {@link BookingRules}; the other
 * modules are mocked. The advice mirrors the mapping of {@code radio-app} so that HTTP statuses are asserted.
 */
@SpringBootTest(classes = DailyWorklistTest.TestApplication.class, properties = {
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.jpa.open-in-view=false"
})
@AutoConfigureMockMvc
class DailyWorklistTest {

    private static final String ADMISSIONS = "DEMO-ADMISSIONS-01";
    private static final String PATIENT = "DEMO-PATIENT-001";
    private static final String OTHER = "DEMO-PATIENT-002";
    private static final String ROOT = "/api/worklists";
    private static final long REQUEST_ID = 101;
    private static final Instant NOW = Instant.parse("2026-12-03T08:00:00Z");
    private static final LocalDate DAY = LocalDate.of(2026, 12, 4);
    private static final LocalDateTime START = DAY.atTime(9, 0);
    private static final UserRef ACTOR = new UserRef(ADMISSIONS, ADMISSIONS, Role.ADMISSIONS);
    private static final String PROFESSIONAL = "DEMO-PROFESSIONAL-01";

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EnableMethodSecurity
    @EntityScan(basePackageClasses = Appointment.class)
    @EnableJpaRepositories(basePackageClasses = AppointmentRepository.class)
    @Import({DailyWorklistService.class, WorklistController.class, BookingRules.class, ErrorAdvice.class})
    static class TestApplication {

        @Bean
        Clock fixedClock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }

    @Autowired private MockMvc mvc;
    @MockitoSpyBean private AppointmentRepository appointments;
    @Autowired private DailyWorklistService service;
    @MockitoBean private IAuditService audit;
    @MockitoBean private INotificationService notifications;
    @MockitoBean private ICatalogueService catalogue;
    @MockitoBean private IConfigurationService configuration;

    @BeforeEach
    void reset() {
        appointments.deleteAll();
        when(configuration.getAppointmentPolicy()).thenReturn(new AppointmentPolicyDto(1, 60, 24));
        when(configuration.getRoomSchedule(eq("RX-1"), any(LocalDate.class))).thenReturn(openAllWeek());
        when(configuration.getRoomSchedule(eq("RX-2"), any(LocalDate.class))).thenReturn(openAllWeek());
        when(catalogue.findTestType("RX-THORAX")).thenReturn(Optional.of(type("RX-1")));
    }

    @Test
    @DisplayName("S1 · the worklist of a day comes in time order and can be filtered by room")
    void theWorklistComesInTimeOrderAndCanBeFilteredByRoom() throws Exception {
        Appointment first = book(PATIENT, "RX-THORAX", "RX-1", START);
        Appointment second = book(OTHER, "RX-THORAX", "RX-1", START.plusHours(2));
        Appointment otherRoom = book(OTHER, "CT-ABDOMEN", "CT-1", START.plusHours(1));

        mvc.perform(get(ROOT + "/daily").param("date", DAY.toString()).param("roomCode", "RX-1").with(admissions()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].appointment.id").value(first.getId()))
                .andExpect(jsonPath("$[1].appointment.id").value(second.getId()))
                .andExpect(jsonPath("$[1].appointment.status").value("BOOKED"))
                .andExpect(jsonPath("$[1].professionalId").doesNotExist());

        assertThat(otherRoom.getId()).isNotNull();
        verify(audit).record(ACTOR, "READ", resource(first));
        verify(audit).record(ACTOR, "READ", resource(second));
        verify(audit, never()).record(ACTOR, "READ", resource(otherRoom));
    }

    @Test
    @DisplayName("S2 · the worklist can be filtered by professional")
    @WithMockUser(username = ADMISSIONS, roles = "ADMISSIONS")
    void theWorklistCanBeFilteredByProfessional() {
        Appointment assigned = book(PATIENT, "RX-THORAX", "RX-1", START);
        assigned.assignProfessional(PROFESSIONAL);
        appointments.saveAndFlush(assigned);
        book(OTHER, "RX-THORAX", "RX-1", START.plusHours(1));

        List<WorklistEntryDto> entries = service.getDailyWorklist(DAY, new WorklistFilter(null, PROFESSIONAL));

        assertThat(entries).extracting(entry -> entry.appointment().id()).containsExactly(assigned.getId());
        assertThat(entries.get(0).professionalId()).contains(PROFESSIONAL);
        verify(audit).record(ACTOR, "READ", resource(assigned));
    }

    @Test
    @DisplayName("S3 · A1: a day without appointments returns an empty list")
    void aDayWithoutAppointmentsIsEmpty() throws Exception {
        mvc.perform(get(ROOT + "/daily").param("date", DAY.toString()).with(admissions()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        verifyNoInteractions(audit, notifications);
    }

    @Test
    @DisplayName("S4 · A2: a cancelled appointment is still listed with its status")
    @WithMockUser(username = ADMISSIONS, roles = "ADMISSIONS")
    void aCancelledAppointmentIsStillListedWithItsStatus() {
        Appointment appointment = book(PATIENT, "RX-THORAX", "RX-1", START);
        assertThat(service.getDailyWorklist(DAY, WorklistFilter.all()))
                .extracting(entry -> entry.appointment().status()).containsExactly(AppointmentStatus.BOOKED);

        appointment.cancel();
        appointments.saveAndFlush(appointment);

        assertThat(service.getDailyWorklist(DAY, WorklistFilter.all()))
                .extracting(entry -> entry.appointment().status()).containsExactly(AppointmentStatus.CANCELLED);
    }

    @Test
    @DisplayName("S5 · reassigning to a compatible free room moves it, audits it and notifies the patient")
    void reassigningToAFreeRoomMovesTheAppointment() throws Exception {
        Appointment appointment = book(PATIENT, "RX-THORAX", "RX-1", START);
        when(catalogue.findTestType("RX-THORAX")).thenReturn(Optional.of(type("RX-2")));

        mvc.perform(reassign(appointment.getId(), "{\"roomCode\":\"RX-2\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.appointment.id").value(appointment.getId()))
                .andExpect(jsonPath("$.appointment.slot.roomCode").value("RX-2"))
                .andExpect(jsonPath("$.appointment.slot.startsAt").value("2026-12-04T09:00:00"))
                .andExpect(jsonPath("$.appointment.status").value("BOOKED"));

        Appointment moved = appointments.findById(appointment.getId()).orElseThrow();
        assertThat(moved.getSlot()).isEqualTo(new Slot("RX-2", START, START.plusMinutes(15)));
        verify(notifications).notify(eq(PATIENT), eq(NotificationType.APPOINTMENT_RESCHEDULED),
                argThat(text -> text.contains("Chest X-ray") && text.contains("room RX-2")
                        && text.contains("04/12/2026 at 09:00")));
        verify(audit).recordInCurrentTransaction(ACTOR, "REASSIGN", resource(appointment));
    }

    @Test
    @DisplayName("S6 · assigning only a professional keeps the room and sends no notice")
    void assigningAProfessionalKeepsTheRoom() throws Exception {
        Appointment appointment = book(PATIENT, "RX-THORAX", "RX-1", START);

        mvc.perform(reassign(appointment.getId(), "{\"professionalId\":\" DEMO-PROFESSIONAL-01 \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.appointment.slot.roomCode").value("RX-1"))
                .andExpect(jsonPath("$.professionalId").value(PROFESSIONAL));

        Appointment assigned = appointments.findById(appointment.getId()).orElseThrow();
        assertThat(assigned.getProfessionalId()).isEqualTo(PROFESSIONAL);
        assertThat(assigned.getSlot()).isEqualTo(new Slot("RX-1", START, START.plusMinutes(15)));
        verifyNoInteractions(notifications);
        verify(audit).recordInCurrentTransaction(ACTOR, "REASSIGN", resource(appointment));
    }

    @Test
    @DisplayName("S7 · a reassignment can change the room and the professional at the same time")
    @WithMockUser(username = ADMISSIONS, roles = "ADMISSIONS")
    void aReassignmentCanChangeBoth() {
        Appointment appointment = book(PATIENT, "RX-THORAX", "RX-1", START);
        when(catalogue.findTestType("RX-THORAX")).thenReturn(Optional.of(type("RX-2")));

        WorklistEntryDto entry = service.reassign(appointment.getId(),
                new ReassignmentDto("RX-2", PROFESSIONAL));

        assertThat(entry.appointment().slot().roomCode()).isEqualTo("RX-2");
        assertThat(entry.professionalId()).contains(PROFESSIONAL);
        Appointment stored = appointments.findById(appointment.getId()).orElseThrow();
        assertThat(stored.getSlot().roomCode()).isEqualTo("RX-2");
        assertThat(stored.getProfessionalId()).isEqualTo(PROFESSIONAL);
    }

    @Test
    @DisplayName("S16 · a reassignment compares its room with the appointment state after locking")
    @WithMockUser(username = ADMISSIONS, roles = "ADMISSIONS")
    void aReassignmentUsesTheRoomAfterLocking() {
        Appointment appointment = book(PATIENT, "RX-THORAX", "RX-1", START);
        doAnswer(invocation -> {
            Appointment concurrentlyMoved = appointments.findById(appointment.getId()).orElseThrow();
            concurrentlyMoved.reassignRoom("RX-2");
            return Optional.of(concurrentlyMoved);
        }).when(appointments).findForUpdate(appointment.getId());

        WorklistEntryDto reassigned = service.reassign(appointment.getId(), new ReassignmentDto("RX-1", null));

        assertThat(reassigned.appointment().slot().roomCode()).isEqualTo("RX-1");
        assertThat(appointments.findById(appointment.getId()).orElseThrow().getSlot().roomCode()).isEqualTo("RX-1");
        verify(notifications).notify(eq(PATIENT), eq(NotificationType.APPOINTMENT_RESCHEDULED),
                argThat(text -> text.contains("room RX-1")));
        verify(audit).recordInCurrentTransaction(ACTOR, "REASSIGN", resource(appointment));
    }

    @Test
    @DisplayName("S8 · E1: an incompatible room is rejected and nothing changes")
    void anIncompatibleRoomIsRejected() throws Exception {
        Appointment appointment = book(PATIENT, "RX-THORAX", "RX-1", START);
        when(catalogue.findTestType("RX-THORAX")).thenReturn(Optional.of(type("RX-2")));

        mvc.perform(reassign(appointment.getId(), "{\"roomCode\":\"US-1\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.reason").value("ROOM_NOT_COMPATIBLE"));

        assertThat(appointments.findById(appointment.getId()).orElseThrow().getSlot())
                .isEqualTo(new Slot("RX-1", START, START.plusMinutes(15)));
        verifyNoInteractions(notifications, audit);
    }

    @Test
    @DisplayName("S9 · E1: a room busy at that time is rejected and nothing changes")
    void aBusyRoomIsRejected() throws Exception {
        Appointment appointment = book(PATIENT, "RX-THORAX", "RX-1", START);
        book(OTHER, "RX-THORAX", "RX-2", START);
        when(catalogue.findTestType("RX-THORAX")).thenReturn(Optional.of(type("RX-2")));

        mvc.perform(reassign(appointment.getId(), "{\"roomCode\":\"RX-2\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.reason").value("SLOT_TAKEN"));

        assertThat(appointments.findById(appointment.getId()).orElseThrow().getSlot().roomCode()).isEqualTo("RX-1");
        verifyNoInteractions(notifications, audit);
    }

    @Test
    @DisplayName("S10 · E1: a room closed at that time is rejected and nothing changes")
    void aClosedRoomIsRejected() throws Exception {
        Appointment appointment = book(PATIENT, "RX-THORAX", "RX-1", START);
        when(catalogue.findTestType("RX-THORAX")).thenReturn(Optional.of(type("RX-2")));
        when(configuration.getRoomSchedule(eq("RX-2"), any(LocalDate.class))).thenReturn(List.of());

        mvc.perform(reassign(appointment.getId(), "{\"roomCode\":\"RX-2\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.reason").value("OUTSIDE_OPENING_HOURS"));

        assertThat(appointments.findById(appointment.getId()).orElseThrow().getSlot().roomCode()).isEqualTo("RX-1");
        verifyNoInteractions(notifications, audit);
    }

    @Test
    @DisplayName("S11 · E2: a cancelled appointment cannot be reassigned")
    void aCancelledAppointmentCannotBeReassigned() throws Exception {
        Appointment appointment = book(PATIENT, "RX-THORAX", "RX-1", START);
        appointment.cancel();
        appointments.saveAndFlush(appointment);

        mvc.perform(reassign(appointment.getId(), "{\"professionalId\":\"" + PROFESSIONAL + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.reason").value("CANCELLED_APPOINTMENT"));

        assertThat(appointments.findById(appointment.getId()).orElseThrow().getProfessionalId()).isNull();
        verifyNoInteractions(notifications, audit);
    }

    @Test
    @DisplayName("S12 · E2: an appointment that has already started cannot be reassigned")
    void aStartedAppointmentCannotBeReassigned() throws Exception {
        Appointment appointment = book(PATIENT, "RX-THORAX", "RX-1", LocalDateTime.parse("2026-12-02T09:00:00"));

        mvc.perform(reassign(appointment.getId(), "{\"professionalId\":\"" + PROFESSIONAL + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.reason").value("PAST_APPOINTMENT"));

        assertThat(appointments.findById(appointment.getId()).orElseThrow().getProfessionalId()).isNull();
        verifyNoInteractions(notifications, audit);
    }

    @Test
    @DisplayName("S13 · E3: an unknown appointment is 404")
    void anUnknownAppointmentIsNotFound() throws Exception {
        mvc.perform(reassign(999, "{\"professionalId\":\"" + PROFESSIONAL + "\"}"))
                .andExpect(status().isNotFound());
        verifyNoInteractions(notifications, audit);
    }

    @Test
    @DisplayName("S14 · E4: the service repeats the role check when it is called without the controller")
    @WithMockUser(username = PATIENT, roles = "PATIENT")
    void theServiceRepeatsTheRoleCheck() {
        Appointment appointment = book(PATIENT, "RX-THORAX", "RX-1", START);

        assertThatThrownBy(() -> service.getDailyWorklist(DAY, WorklistFilter.all()))
                .isInstanceOf(ForbiddenOperationException.class);
        assertThatThrownBy(() -> service.reassign(appointment.getId(), new ReassignmentDto(null, PROFESSIONAL)))
                .isInstanceOf(ForbiddenOperationException.class);
        verifyNoInteractions(notifications, audit);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PATIENT", "PHYSICIAN", "ADMINISTRATOR"})
    @DisplayName("S14 · E4: every endpoint is 403 for a role that is not admissions")
    void everyEndpointIsForbiddenForOtherRoles(String role) throws Exception {
        Appointment appointment = book(PATIENT, "RX-THORAX", "RX-1", START);

        for (MockHttpServletRequestBuilder call : endpoints(appointment)) {
            mvc.perform(call.with(user("DEMO-USER").roles(role)).with(csrf())).andExpect(status().isForbidden());
        }
        verifyNoInteractions(notifications, audit);
    }

    @Test
    @DisplayName("S14 · E4: every endpoint is 401 without a session")
    void everyEndpointIsUnauthorizedWithoutASession() throws Exception {
        Appointment appointment = book(PATIENT, "RX-THORAX", "RX-1", START);

        for (MockHttpServletRequestBuilder call : endpoints(appointment)) {
            mvc.perform(call.with(csrf())).andExpect(status().isUnauthorized());
        }
        verifyNoInteractions(notifications, audit);
    }

    @Test
    @DisplayName("S15 · a reassignment without a room and without a professional is 400")
    void aReassignmentWithoutATargetIsRejected() throws Exception {
        Appointment appointment = book(PATIENT, "RX-THORAX", "RX-1", START);

        for (String body : new String[]{"{}", "{\"roomCode\":\"   \",\"professionalId\":\"  \"}", ""}) {
            MockHttpServletRequestBuilder call = post(ROOT + "/{id}/reassign", appointment.getId())
                    .with(admissions()).with(csrf());
            if (!body.isEmpty()) {
                call.contentType("application/json").content(body);
            }
            mvc.perform(call).andExpect(status().isBadRequest());
        }
        verifyNoInteractions(notifications, audit);
    }

    @Test
    @DisplayName("S15 · a professional identifier longer than the column is 400")
    @WithMockUser(username = ADMISSIONS, roles = "ADMISSIONS")
    void aTooLongProfessionalIsRejected() {
        Appointment appointment = book(PATIENT, "RX-THORAX", "RX-1", START);

        assertThatThrownBy(() -> service.reassign(appointment.getId(), new ReassignmentDto(null, "P".repeat(193))))
                .isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> service.reassign(appointment.getId(), new ReassignmentDto("R".repeat(65), null)))
                .isInstanceOf(DomainException.class);
        verifyNoInteractions(notifications, audit);
    }

    @Test
    @DisplayName("S15 · a missing or malformed date is 400")
    void aMissingOrMalformedDateIsRejected() throws Exception {
        mvc.perform(get(ROOT + "/daily").with(admissions())).andExpect(status().isBadRequest());
        mvc.perform(get(ROOT + "/daily").param("date", "not-a-date").with(admissions()))
                .andExpect(status().isBadRequest());
    }

    private Appointment book(String patientId, String testTypeCode, String roomCode, LocalDateTime start) {
        return appointments.saveAndFlush(Appointment.book(REQUEST_ID, patientId, testTypeCode,
                new Slot(roomCode, start, start.plusMinutes(15)), NOW));
    }

    private static List<OpeningHoursDto> openAllWeek() {
        return Arrays.stream(DayOfWeek.values())
                .map(day -> new OpeningHoursDto(day, LocalTime.of(8, 0), LocalTime.of(20, 0)))
                .toList();
    }

    private static TestTypeDto type(String room) {
        return new TestTypeDto("RX-THORAX", "Chest X-ray", Modality.XRAY, room, 15, "", false, false, "", false, true);
    }

    private static MockHttpServletRequestBuilder reassign(long id, String body) {
        return post(ROOT + "/{id}/reassign", id).with(admissions()).with(csrf())
                .contentType("application/json").content(body);
    }

    private static MockHttpServletRequestBuilder[] endpoints(Appointment appointment) {
        return new MockHttpServletRequestBuilder[]{
            get(ROOT + "/daily").param("date", DAY.toString()),
            post(ROOT + "/{id}/reassign", appointment.getId()).contentType("application/json")
                    .content("{\"professionalId\":\"" + PROFESSIONAL + "\"}")
        };
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor admissions() {
        return user(ADMISSIONS).roles("ADMISSIONS");
    }

    private static String resource(Appointment appointment) {
        return "patient/" + appointment.getPatientId() + "/appointment/" + appointment.getId();
    }

    /** Mirror of {@code radio-app}'s advice, plus the reason of a rejected booking so it can be asserted. */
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
        ResponseEntity<Map<String, String>> changeRejected(AppointmentChangeRejectedException exception) {
            return body(HttpStatus.BAD_REQUEST, "bad_request", exception.getMessage(), exception.reason().name());
        }

        @ExceptionHandler(DomainException.class)
        ResponseEntity<Map<String, String>> badRequest(DomainException exception) {
            return body(HttpStatus.BAD_REQUEST, "bad_request", exception.getMessage(), null);
        }

        private static ResponseEntity<Map<String, String>> body(HttpStatus status, String error, String message,
                String reason) {
            Map<String, String> payload = new java.util.LinkedHashMap<>();
            payload.put("error", error);
            payload.put("message", message == null || message.isBlank() ? status.getReasonPhrase() : message);
            if (reason != null) {
                payload.put("reason", reason);
            }
            return ResponseEntity.status(status).body(payload);
        }
    }
}
