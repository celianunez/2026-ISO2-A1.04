package es.uclm.sescam.execution;

import es.uclm.sescam.audit.api.AuditResult;
import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.common.api.DomainException;
import es.uclm.sescam.common.api.ForbiddenOperationException;
import es.uclm.sescam.common.api.NotFoundException;
import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.common.api.UserRef;
import es.uclm.sescam.execution.api.ExecutionData;
import es.uclm.sescam.execution.api.ExecutionRejectedException;
import es.uclm.sescam.execution.application.ExecutionService;
import es.uclm.sescam.execution.domain.Execution;
import es.uclm.sescam.execution.infrastructure.ExecutionRepository;
import es.uclm.sescam.execution.infrastructure.IncidentRepository;
import es.uclm.sescam.execution.web.ExecutionController;
import es.uclm.sescam.request.api.IRequestService;
import es.uclm.sescam.request.api.IllegalStatusTransitionException;
import es.uclm.sescam.request.api.RequestDto;
import es.uclm.sescam.request.api.RequestOwnershipDto;
import es.uclm.sescam.request.api.RequestFilter;
import es.uclm.sescam.request.api.RequestStatus;
import es.uclm.sescam.scheduling.api.AppointmentDto;
import es.uclm.sescam.scheduling.api.AppointmentStatus;
import es.uclm.sescam.scheduling.api.ISchedulingService;
import es.uclm.sescam.scheduling.api.SlotDto;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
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
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * CU-10-S (#173), test cases 1–13 approved by the coordinator. H2 and the real repository; {@code radio-request},
 * {@code radio-scheduling} and {@code radio-audit} are mocked. The advice mirrors the mapping of {@code radio-app} so
 * that HTTP statuses are asserted. "Now" is 07/12/2026 10:00 in the hospital (09:00 UTC).
 */
@SpringBootTest(classes = ExecutionsTest.TestApplication.class, properties = {
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.jpa.open-in-view=false"
})
@AutoConfigureMockMvc
class ExecutionsTest {

    private static final String PHYSICIAN = "DEMO-PHYSICIAN-01";
    private static final String OTHER_PHYSICIAN = "DEMO-PHYSICIAN-02";
    private static final String PATIENT = "DEMO-PATIENT-001";
    private static final String ROOT = "/api/executions";
    private static final long REQUEST_ID = 41;
    private static final long APPOINTMENT_ID = 7;
    private static final Instant NOW = Instant.parse("2026-12-07T09:00:00Z");
    private static final LocalDateTime HOSPITAL_NOW = LocalDateTime.parse("2026-12-07T10:00:00");
    private static final LocalDateTime SLOT_START = LocalDateTime.parse("2026-12-07T09:30:00");
    private static final UserRef ACTOR = new UserRef(PHYSICIAN, PHYSICIAN, Role.PHYSICIAN);
    private static final String REQUEST_RESOURCE = "patient/" + PATIENT + "/request/" + REQUEST_ID;

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EnableMethodSecurity
    @EntityScan(basePackageClasses = Execution.class)
    @EnableJpaRepositories(basePackageClasses = ExecutionRepository.class)
    @Import({ExecutionService.class, ExecutionController.class, ErrorAdvice.class})
    static class TestApplication {

        @Bean
        Clock fixedClock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }

    @Autowired private MockMvc mvc;
    @Autowired private ExecutionRepository executions;
    @Autowired private IncidentRepository incidents;
    @Autowired private ExecutionService service;
    @MockitoBean private IRequestService requests;
    @MockitoBean private ISchedulingService scheduling;
    @MockitoBean private IAuditService audit;

    @BeforeEach
    void eligibleAppointment() {
        incidents.deleteAll();
        executions.deleteAll();
        givenRequest(RequestStatus.SCHEDULED, PHYSICIAN);
        givenAppointment(AppointmentStatus.BOOKED, SLOT_START);
    }

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("1 · main flow: the execution is saved, the request is marked performed once and the write is audited")
    void recordsTheExecution() throws Exception {
        record(validBody())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.requestId").value(REQUEST_ID))
                .andExpect(jsonPath("$.appointmentId").value(APPOINTMENT_ID))
                .andExpect(jsonPath("$.actualStart").value("2026-12-07T09:35:00"))
                .andExpect(jsonPath("$.actualEnd").value("2026-12-07T09:50:00"))
                .andExpect(jsonPath("$.roomOrEquipment").value("RX-1"))
                .andExpect(jsonPath("$.observations").value("No contrast"))
                .andExpect(jsonPath("$.physicianId").value(PHYSICIAN))
                .andExpect(jsonPath("$.recordedAt").value("2026-12-07T09:00:00Z"))
                .andExpect(jsonPath("$.incidents.length()").value(0));

        Execution saved = executions.findAll().get(0);
        assertThat(executions.count()).isEqualTo(1);
        verify(requests, times(1)).markPerformed(REQUEST_ID);
        verify(audit).recordInCurrentTransaction(ACTOR, "CREATE", REQUEST_RESOURCE + "/execution/" + saved.getId());
    }

    @Test
    @DisplayName("2 · late documentation: a slot that ended hours ago can still be recorded while the request is scheduled")
    void acceptsLateDocumentation() throws Exception {
        givenAppointment(AppointmentStatus.CONFIRMED, LocalDateTime.parse("2026-12-07T06:00:00"));

        record(body("2026-12-07T06:05", "2026-12-07T06:20", "RX-1", ""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.observations").value(""));
        verify(requests).markPerformed(REQUEST_ID);
    }

    @ParameterizedTest(name = "3 · request {0} → REQUEST_NOT_SCHEDULED")
    @EnumSource(value = RequestStatus.class, names = {"PENDING_APPOINTMENT", "PERFORMED", "REPORTED", "CANCELLED"})
    @DisplayName("3 · E1: a request that is not scheduled is rejected and nothing changes")
    void rejectsARequestThatIsNotScheduled(RequestStatus status) throws Exception {
        givenRequest(status, PHYSICIAN);

        record(validBody()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.reason").value("REQUEST_NOT_SCHEDULED"));
        assertNothingRecorded();
    }

    @Test
    @DisplayName("3 · E1: a cancelled appointment is rejected and nothing changes")
    void rejectsACancelledAppointment() throws Exception {
        givenAppointment(AppointmentStatus.CANCELLED, SLOT_START);

        record(validBody()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.reason").value("APPOINTMENT_CANCELLED"));
        assertNothingRecorded();
    }

    @Test
    @DisplayName("3 · E1: an appointment that has not started is rejected and nothing changes")
    void rejectsAnAppointmentThatHasNotStarted() throws Exception {
        givenAppointment(AppointmentStatus.BOOKED, HOSPITAL_NOW.plusMinutes(1));

        record(validBody()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.reason").value("APPOINTMENT_NOT_STARTED"));
        assertNothingRecorded();
    }

    @Test
    @DisplayName("3 · E1: an appointment that starts exactly now has started")
    void anAppointmentStartingNowHasStarted() throws Exception {
        givenAppointment(AppointmentStatus.BOOKED, HOSPITAL_NOW);

        record(body("2026-12-07T09:41", "2026-12-07T10:00", "RX-1", null)).andExpect(status().isCreated());
    }

    @Test
    @DisplayName("4 · a repeated submission is ALREADY_RECORDED, not REQUEST_NOT_SCHEDULED: one execution, status change and audit")
    void aRepeatedSubmissionIsAlreadyRecorded() throws Exception {
        record(validBody()).andExpect(status().isCreated());
        givenRequest(RequestStatus.PERFORMED, PHYSICIAN);

        record(validBody()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.reason").value("ALREADY_RECORDED"));

        assertThat(executions.count()).isEqualTo(1);
        verify(requests, times(1)).markPerformed(REQUEST_ID);
        verify(audit, times(1)).recordInCurrentTransaction(any(), eq("CREATE"), anyString());
    }

    @Test
    @DisplayName("5 · two concurrent submissions: one succeeds and the other is ALREADY_RECORDED")
    void concurrentSubmissionsRecordOneExecution() throws Exception {
        CyclicBarrier together = new CyclicBarrier(2);
        AppointmentDto appointment = appointment(AppointmentStatus.BOOKED, SLOT_START);
        when(scheduling.findAppointmentForUpdate(APPOINTMENT_ID)).thenAnswer(invocation -> {
            together.await(5, TimeUnit.SECONDS);
            return Optional.of(appointment);
        });
        ExecutionData data = new ExecutionData(LocalDateTime.parse("2026-12-07T09:35:00"),
                LocalDateTime.parse("2026-12-07T09:50:00"), "RX-1", "");
        Callable<String> submit = () -> {
            signInAsPhysician();
            try {
                service.registerExecution(APPOINTMENT_ID, data);
                return "RECORDED";
            } catch (ExecutionRejectedException rejected) {
                return rejected.reason().name();
            } finally {
                SecurityContextHolder.clearContext();
            }
        };

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<String>> results = pool.invokeAll(List.of(submit, submit), 30, TimeUnit.SECONDS);
            List<String> outcomes = new ArrayList<>();
            for (Future<String> result : results) {
                outcomes.add(result.get());
            }
            assertThat(outcomes).containsExactlyInAnyOrder("RECORDED", "ALREADY_RECORDED");
        } finally {
            pool.shutdownNow();
        }
        assertThat(executions.count()).isEqualTo(1);
        verify(requests, times(1)).markPerformed(REQUEST_ID);
        verify(audit, times(1)).recordInCurrentTransaction(any(), eq("CREATE"), anyString());
    }

    @Test
    @DisplayName("6 · rollback: if marking the request performed fails, no execution is left")
    void aFailedStatusChangeLeavesNoExecution() {
        doThrow(new IllegalStateException("database down")).when(requests).markPerformed(REQUEST_ID);
        signInAsPhysician();

        assertThatThrownBy(() -> service.registerExecution(APPOINTMENT_ID, validData()))
                .isInstanceOf(IllegalStateException.class);
        assertThat(executions.count()).isZero();
        verify(audit, never()).recordInCurrentTransaction(any(), anyString(), anyString());
    }

    @Test
    @DisplayName("6 · rollback: a request that changed status meanwhile is REQUEST_NOT_SCHEDULED and no execution is left")
    void aRequestChangedMeanwhileLeavesNoExecution() {
        doThrow(new IllegalStatusTransitionException(REQUEST_ID, RequestStatus.CANCELLED, RequestStatus.PERFORMED))
                .when(requests).markPerformed(REQUEST_ID);
        signInAsPhysician();

        assertThatThrownBy(() -> service.registerExecution(APPOINTMENT_ID, validData()))
                .isInstanceOfSatisfying(ExecutionRejectedException.class, rejected -> assertThat(rejected.reason())
                        .isEqualTo(ExecutionRejectedException.Reason.REQUEST_NOT_SCHEDULED));
        assertThat(executions.count()).isZero();
    }

    @Test
    @DisplayName("6 · rollback: if the audit entry fails, no execution is left (D-45)")
    void aFailedAuditLeavesNoExecution() {
        doThrow(new IllegalStateException("audit down")).when(audit)
                .recordInCurrentTransaction(any(), eq("CREATE"), anyString());
        signInAsPhysician();

        assertThatThrownBy(() -> service.registerExecution(APPOINTMENT_ID, validData()))
                .isInstanceOf(IllegalStateException.class);
        assertThat(executions.count()).isZero();
    }

    @ParameterizedTest(name = "7 · start={0}, end={1}, room={2} → {3}")
    @CsvSource(value = {
        "NULL,             2026-12-07T09:50, RX-1, actualStart",
        "2026-12-07T09:35, NULL,             RX-1, actualEnd",
        "2026-12-07T09:35, 2026-12-07T09:35, RX-1, actualEnd",
        "2026-12-07T09:50, 2026-12-07T09:35, RX-1, actualEnd",
        "2026-12-07T10:01, 2026-12-07T10:30, RX-1, actualStart",
        "2026-12-07T09:35, 2026-12-07T10:01, RX-1, actualEnd",
        "2026-12-07T09:35, 2026-12-07T09:50, '  ', roomOrEquipment",
        "2026-12-07T09:35, 2026-12-07T09:50, NULL, roomOrEquipment"
    }, nullValues = "NULL")
    @DisplayName("7 · E2: invalid data are rejected with the field and nothing changes")
    void rejectsInvalidData(String start, String end, String room, String field) throws Exception {
        record(body(start, end, room, "")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.field").value(field));
        assertNothingRecorded();
    }

    @Test
    @DisplayName("7 · E2: no body, too long a room and too long observations are rejected with the field")
    void rejectsAMissingBodyAndTooLongTexts() throws Exception {
        mvc.perform(post(ROOT + "/appointments/" + APPOINTMENT_ID).with(physician()).with(csrf()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.field").value("actualStart"));
        record(body("2026-12-07T09:35", "2026-12-07T09:50", "R".repeat(Execution.MAX_ROOM_LENGTH + 1), ""))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.field").value("roomOrEquipment"));
        record(body("2026-12-07T09:35", "2026-12-07T09:50", "RX-1", "o".repeat(Execution.MAX_OBSERVATIONS_LENGTH + 1)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.field").value("observations"));
        assertNothingRecorded();
    }

    @Test
    @DisplayName("8 · E3: an unknown appointment or request is 404 and nothing changes")
    void unknownAppointmentOrRequestIsNotFound() throws Exception {
        when(scheduling.findAppointmentForUpdate(99)).thenReturn(Optional.empty());
        mvc.perform(post(ROOT + "/appointments/99").with(physician()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(validBody()))
                .andExpect(status().isNotFound());

        when(requests.findOwnership(REQUEST_ID)).thenReturn(Optional.empty());
        record(validBody()).andExpect(status().isNotFound());
        assertNothingRecorded();
    }

    @Test
    @DisplayName("8 · E3: a request of another physician is 403, the denied access is audited and nothing is saved")
    void anotherPhysiciansRequestIsForbiddenAndAudited() throws Exception {
        givenRequest(RequestStatus.SCHEDULED, OTHER_PHYSICIAN);

        record(validBody()).andExpect(status().isForbidden());

        verify(audit).record(ACTOR, "CREATE", REQUEST_RESOURCE + "/execution", AuditResult.FAILURE);
        assertNothingRecorded();
    }

    @Test
    @DisplayName("9 · A1: incidents are appended and audited, the status does not change, and they come in the order they happened")
    void appendsIncidents() throws Exception {
        long executionId = recordedExecution();

        incident(executionId, "{\"type\":\"TECHNICAL\",\"occurredAt\":\"2026-12-07T09:45\",\"description\":\" Detector restarted \"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.executionId").value(executionId))
                .andExpect(jsonPath("$.type").value("TECHNICAL"))
                .andExpect(jsonPath("$.description").value("Detector restarted"))
                .andExpect(jsonPath("$.recordedBy").value(PHYSICIAN))
                .andExpect(jsonPath("$.recordedAt").value("2026-12-07T09:00:00Z"));
        incident(executionId, "{\"type\":\"PATIENT_ABSENT\",\"occurredAt\":\"2026-12-07T09:31\",\"description\":\"Left before the second view\"}")
                .andExpect(status().isCreated());
        givenRequest(RequestStatus.PERFORMED, PHYSICIAN);

        mvc.perform(get(ROOT + "/by-request/" + REQUEST_ID).with(physician()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.incidents.length()").value(2))
                .andExpect(jsonPath("$.incidents[0].type").value("PATIENT_ABSENT"))
                .andExpect(jsonPath("$.incidents[1].type").value("TECHNICAL"));
        verify(requests, times(1)).markPerformed(REQUEST_ID);
        verify(audit, times(2)).recordInCurrentTransaction(eq(ACTOR), eq("CREATE"),
                org.mockito.ArgumentMatchers.startsWith(REQUEST_RESOURCE + "/execution/" + executionId + "/incident/"));
    }

    @ParameterizedTest(name = "10 · {0} → {1}")
    @CsvSource(delimiter = '|', value = {
        "{\"occurredAt\":\"2026-12-07T09:45\",\"description\":\"x\"}                     | type",
        "{\"type\":\"CLINICAL\",\"description\":\"x\"}                                     | occurredAt",
        "{\"type\":\"CLINICAL\",\"occurredAt\":\"2026-12-07T10:01\",\"description\":\"x\"} | occurredAt",
        "{\"type\":\"CLINICAL\",\"occurredAt\":\"2026-12-07T09:45\",\"description\":\" \"} | description",
        "{\"type\":\"CLINICAL\",\"occurredAt\":\"2026-12-07T09:45\"}                       | description"
    })
    @DisplayName("10 · an invalid incident is rejected with the field and nothing is appended")
    void rejectsAnInvalidIncident(String json, String field) throws Exception {
        long executionId = recordedExecution();

        incident(executionId, json).andExpect(status().isBadRequest()).andExpect(jsonPath("$.field").value(field));
        assertThat(incidents.count()).isZero();
    }

    @Test
    @DisplayName("10 · an incident without body or with too long a description is rejected with the field")
    void rejectsAnIncidentWithoutBodyOrTooLong() throws Exception {
        long executionId = recordedExecution();

        mvc.perform(post(ROOT + "/" + executionId + "/incidents").with(physician()).with(csrf()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.field").value("type"));
        incident(executionId, "{\"type\":\"CLINICAL\",\"occurredAt\":\"2026-12-07T09:45\",\"description\":\""
                + "d".repeat(1001) + "\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.field").value("description"));
    }

    @Test
    @DisplayName("10 · an incident of an unknown execution is 404; of another physician's request, 403 and audited")
    void incidentOfUnknownOrForeignExecution() throws Exception {
        long executionId = recordedExecution();
        String json = "{\"type\":\"CLINICAL\",\"occurredAt\":\"2026-12-07T09:45\",\"description\":\"Dizziness\"}";

        incident(executionId + 1000, json).andExpect(status().isNotFound());
        givenRequest(RequestStatus.PERFORMED, OTHER_PHYSICIAN);
        incident(executionId, json).andExpect(status().isForbidden());

        verify(audit).record(ACTOR, "CREATE", REQUEST_RESOURCE + "/execution/" + executionId + "/incident",
                AuditResult.FAILURE);
        assertThat(incidents.count()).isZero();
    }

    @ParameterizedTest(name = "11 · A3: the execution is returned and its read audited while the request is {0}")
    @EnumSource(value = RequestStatus.class, names = {"PERFORMED", "REPORTED"})
    @DisplayName("11 · A3: the execution is returned and its read audited, also once the request is reported")
    void returnsTheExecution(RequestStatus status) throws Exception {
        long executionId = recordedExecution();
        givenRequest(status, PHYSICIAN);

        mvc.perform(get(ROOT + "/by-request/" + REQUEST_ID).with(physician()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(executionId))
                .andExpect(jsonPath("$.roomOrEquipment").value("RX-1"));
        verify(audit).record(ACTOR, "READ", REQUEST_RESOURCE + "/execution/" + executionId);
    }

    @Test
    @DisplayName("11 · A3: a request without execution is 204 and not audited; unknown is 404; another physician's is 403")
    void executionOfARequestWithoutOneUnknownOrForeign() throws Exception {
        mvc.perform(get(ROOT + "/by-request/" + REQUEST_ID).with(physician()))
                .andExpect(status().isNoContent()).andExpect(content().string(""));
        verifyNoInteractions(audit);

        when(requests.findOwnership(98)).thenReturn(Optional.empty());
        mvc.perform(get(ROOT + "/by-request/98").with(physician())).andExpect(status().isNotFound());

        givenRequest(RequestStatus.PERFORMED, OTHER_PHYSICIAN);
        mvc.perform(get(ROOT + "/by-request/" + REQUEST_ID).with(physician())).andExpect(status().isForbidden());
        verify(audit).record(ACTOR, "READ", REQUEST_RESOURCE + "/execution", AuditResult.FAILURE);
    }

    @Test
    @DisplayName("12 · queue: the physician's scheduled requests with a current appointment, by start of the appointment")
    void listsTheQueue() throws Exception {
        when(requests.find(new RequestFilter(null, RequestStatus.SCHEDULED, null))).thenReturn(List.of(
                request(51, RequestStatus.SCHEDULED, PHYSICIAN),
                request(52, RequestStatus.SCHEDULED, PHYSICIAN),
                request(53, RequestStatus.SCHEDULED, PHYSICIAN),
                request(54, RequestStatus.SCHEDULED, OTHER_PHYSICIAN)));
        when(scheduling.findCurrentAppointmentByRequestId(51)).thenReturn(Optional.of(
                appointment(71, 51, AppointmentStatus.BOOKED, LocalDateTime.parse("2026-12-07T12:00:00"))));
        when(scheduling.findCurrentAppointmentByRequestId(52)).thenReturn(Optional.empty());
        when(scheduling.findCurrentAppointmentByRequestId(53)).thenReturn(Optional.of(
                appointment(73, 53, AppointmentStatus.CONFIRMED, LocalDateTime.parse("2026-12-07T08:30:00"))));
        when(scheduling.findCurrentAppointmentByRequestId(54)).thenReturn(Optional.of(
                appointment(74, 54, AppointmentStatus.BOOKED, LocalDateTime.parse("2026-12-07T08:00:00"))));

        mvc.perform(get(ROOT + "/scheduled").with(physician()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].requestId").value(53))
                .andExpect(jsonPath("$[0].appointmentId").value(73))
                .andExpect(jsonPath("$[0].testTypeCode").value("RX-THORAX"))
                .andExpect(jsonPath("$[0].patientId").value(PATIENT))
                .andExpect(jsonPath("$[0].slot.roomCode").value("RX-1"))
                .andExpect(jsonPath("$[0].slot.startsAt").value("2026-12-07T08:30:00"))
                .andExpect(jsonPath("$[1].requestId").value(51));
        verify(scheduling, never()).findCurrentAppointmentByRequestId(54);
    }

    @Test
    @DisplayName("13 · E4: without a session every endpoint is 401 and nothing is read or written")
    void withoutSessionIsUnauthorized() throws Exception {
        for (MockHttpServletRequestBuilder call : endpoints()) {
            mvc.perform(call.with(csrf())).andExpect(status().isUnauthorized());
        }
        verifyNoInteractions(requests, scheduling, audit);
        assertThat(executions.count()).isZero();
    }

    @ParameterizedTest(name = "13 · E4: role {0} gets 403 on every endpoint")
    @CsvSource({"ADMISSIONS", "ADMINISTRATOR", "PATIENT"})
    @DisplayName("13 · E4: a user without the physician role gets 403 and nothing is read or written")
    void otherRolesAreForbidden(String role) throws Exception {
        for (MockHttpServletRequestBuilder call : endpoints()) {
            mvc.perform(call.with(user("DEMO-USER").roles(role)).with(csrf())).andExpect(status().isForbidden());
        }
        verifyNoInteractions(requests, scheduling, audit);
        assertThat(executions.count()).isZero();
    }

    @Test
    @DisplayName("13 · the service checks the physician role again, without the controller (D-09)")
    void theServiceChecksTheRoleAgain() {
        assertThatThrownBy(() -> service.registerExecution(APPOINTMENT_ID, validData()))
                .isInstanceOf(ForbiddenOperationException.class);
        assertThatThrownBy(() -> service.getExecution(REQUEST_ID)).isInstanceOf(ForbiddenOperationException.class);
        assertThatThrownBy(() -> service.listScheduled()).isInstanceOf(ForbiddenOperationException.class);
        verifyNoInteractions(requests, scheduling, audit);
    }

    // --- helpers ---

    private long recordedExecution() throws Exception {
        record(validBody()).andExpect(status().isCreated());
        return executions.findAll().get(0).getId();
    }

    private ResultActions record(String json) throws Exception {
        return mvc.perform(post(ROOT + "/appointments/" + APPOINTMENT_ID).with(physician()).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions incident(long executionId, String json) throws Exception {
        return mvc.perform(post(ROOT + "/" + executionId + "/incidents").with(physician()).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private static List<MockHttpServletRequestBuilder> endpoints() {
        String json = "{}";
        return List.of(
                get(ROOT + "/scheduled"),
                post(ROOT + "/appointments/" + APPOINTMENT_ID).contentType(MediaType.APPLICATION_JSON).content(json),
                post(ROOT + "/1/incidents").contentType(MediaType.APPLICATION_JSON).content(json),
                get(ROOT + "/by-request/" + REQUEST_ID));
    }

    private void assertNothingRecorded() {
        assertThat(executions.count()).isZero();
        verify(requests, never()).markPerformed(anyLong());
        verify(audit, never()).recordInCurrentTransaction(any(), anyString(), anyString());
    }

    private static String validBody() {
        return body("2026-12-07T09:35", "2026-12-07T09:50", "RX-1", "No contrast");
    }

    private static ExecutionData validData() {
        return new ExecutionData(LocalDateTime.parse("2026-12-07T09:35:00"), LocalDateTime.parse("2026-12-07T09:50:00"),
                "RX-1", "No contrast");
    }

    private static String body(String start, String end, String room, String observations) {
        return "{\"actualStart\":" + quoted(start) + ",\"actualEnd\":" + quoted(end)
                + ",\"roomOrEquipment\":" + quoted(room) + ",\"observations\":" + quoted(observations) + "}";
    }

    private static String quoted(String value) {
        return value == null ? "null" : "\"" + value + "\"";
    }

    private void givenRequest(RequestStatus status, String physicianId) {
        when(requests.findOwnership(REQUEST_ID))
                .thenReturn(Optional.of(new RequestOwnershipDto(REQUEST_ID, PATIENT, physicianId, status)));
    }

    private void givenAppointment(AppointmentStatus status, LocalDateTime startsAt) {
        when(scheduling.findAppointmentForUpdate(APPOINTMENT_ID)).thenReturn(Optional.of(appointment(status, startsAt)));
    }

    private static RequestDto request(long id, RequestStatus status, String physicianId) {
        return new RequestDto(id, PATIENT, "RX-THORAX", "Persistent cough", "Rule out pneumonia", "ROUTINE", status,
                physicianId, Instant.parse("2026-12-01T08:00:00Z"));
    }

    private static AppointmentDto appointment(AppointmentStatus status, LocalDateTime startsAt) {
        return appointment(APPOINTMENT_ID, REQUEST_ID, status, startsAt);
    }

    private static AppointmentDto appointment(long id, long requestId, AppointmentStatus status,
            LocalDateTime startsAt) {
        return new AppointmentDto(id, requestId, PATIENT, "RX-THORAX", new SlotDto("RX-1", startsAt,
                startsAt.plusMinutes(15)), Instant.parse("2026-12-02T08:00:00Z"), status, Optional.empty());
    }

    private static RequestPostProcessor physician() {
        return user(PHYSICIAN).roles("PHYSICIAN");
    }

    private static void signInAsPhysician() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(PHYSICIAN, "n/a",
                List.of(new SimpleGrantedAuthority("ROLE_PHYSICIAN"))));
    }

    @RestControllerAdvice
    static class ErrorAdvice {

        @ExceptionHandler(NotFoundException.class)
        ResponseEntity<Map<String, String>> notFound(NotFoundException exception) {
            return body(HttpStatus.NOT_FOUND, "not_found", exception.getMessage());
        }

        @ExceptionHandler(ForbiddenOperationException.class)
        ResponseEntity<Map<String, String>> forbidden(ForbiddenOperationException exception) {
            return body(HttpStatus.FORBIDDEN, "forbidden", exception.getMessage());
        }

        @ExceptionHandler(DomainException.class)
        ResponseEntity<Map<String, String>> badRequest(DomainException exception) {
            return body(HttpStatus.BAD_REQUEST, "bad_request", exception.getMessage());
        }

        private static ResponseEntity<Map<String, String>> body(HttpStatus status, String error, String message) {
            Map<String, String> payload = new LinkedHashMap<>();
            payload.put("error", error);
            payload.put("message", message);
            return ResponseEntity.status(status).body(payload);
        }
    }
}
