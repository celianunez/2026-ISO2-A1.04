package es.uclm.sescam.execution;

import es.uclm.sescam.audit.api.AuditResult;
import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.common.api.ForbiddenOperationException;
import es.uclm.sescam.common.api.NotFoundException;
import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.common.api.UserRef;
import es.uclm.sescam.execution.api.ExecutionData;
import es.uclm.sescam.execution.api.ExecutionRejectedException;
import es.uclm.sescam.execution.api.IExecutionService;
import es.uclm.sescam.execution.api.IncidentData;
import es.uclm.sescam.execution.api.IncidentType;
import es.uclm.sescam.execution.api.InvalidExecutionException;
import es.uclm.sescam.request.api.IRequestService;
import es.uclm.sescam.request.api.RequestOwnershipDto;
import es.uclm.sescam.request.api.RequestStatus;
import es.uclm.sescam.scheduling.api.AppointmentDto;
import es.uclm.sescam.scheduling.api.AppointmentStatus;
import es.uclm.sescam.scheduling.api.ISchedulingService;
import es.uclm.sescam.scheduling.api.SlotDto;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@SpringBootTest(classes = ExecutionsTest.TestApplication.class, properties = {
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.jpa.open-in-view=false"
})
@WithMockUser(username = ExecutionServiceContractTest.PHYSICIAN, roles = "PHYSICIAN")
class ExecutionServiceContractTest {

    static final String PHYSICIAN = "DEMO-PHYSICIAN-01";
    private static final String PATIENT = "DEMO-PATIENT-001";
    private static final String OTHER_PATIENT = "DEMO-PATIENT-002";
    private static final UserRef PHYSICIAN_ACTOR = new UserRef(PHYSICIAN, PHYSICIAN, Role.PHYSICIAN);
    private static final String ROOM = "RX-1";
    private static final LocalDate DATE = LocalDate.of(2026, 12, 7);
    private static final LocalDateTime START = DATE.atTime(9, 30);
    private static final ExecutionData DATA = new ExecutionData(START, START.plusMinutes(15), ROOM, "");
    private static final IncidentData ABSENCE = new IncidentData(IncidentType.PATIENT_ABSENT, START, "Fictitious absence");

    @Autowired private IExecutionService executions;
    @MockitoBean private IRequestService requests;
    @MockitoBean private ISchedulingService scheduling;
    @MockitoBean private IAuditService audit;

    @Test
    void registerExecutionRecordsTheExamAndRejectsADuplicateBeforeCheckingRequestStatus() {
        long id = 101;
        givenRequest(id, RequestStatus.SCHEDULED, PHYSICIAN, PATIENT);
        givenAppointment(id, AppointmentStatus.BOOKED, START);

        var recorded = executions.registerExecution(id, DATA);
        assertThat(recorded.requestId()).isEqualTo(id);
        assertThat(recorded.appointmentId()).isEqualTo(id);
        assertThat(recorded.actualStart()).isEqualTo(START);
        assertThat(recorded.incidents()).isEmpty();
        givenRequest(id, RequestStatus.PERFORMED, PHYSICIAN, PATIENT);
        assertRejection(id, ExecutionRejectedException.Reason.ALREADY_RECORDED);
        assertThat(executions.getExecution(id)).contains(recorded);
        verify(requests).markPerformed(id);
        String resource = executionResource(id, recorded.id());
        verify(audit).recordInCurrentTransaction(PHYSICIAN_ACTOR, "CREATE", resource);
        verify(audit).recordInCurrentTransaction(eq(PHYSICIAN_ACTOR), eq("CREATE"), anyString());
        verify(audit).record(PHYSICIAN_ACTOR, "READ", resource);
    }

    @Test
    void markPerformedFailureRollsBackExecution() {
        long id = 108;
        givenRequest(id, RequestStatus.SCHEDULED, PHYSICIAN, PATIENT);
        givenAppointment(id, AppointmentStatus.BOOKED, START);
        var failure = new IllegalStateException("Fictitious request status failure");
        doThrow(failure).when(requests).markPerformed(id);

        assertThatThrownBy(() -> executions.registerExecution(id, DATA)).isSameAs(failure);
        assertThat(executions.getExecution(id)).isEmpty();
        verifyNoInteractions(audit);
    }

    @Test
    void auditFailureRollsBackExecution() {
        long id = 109;
        givenRequest(id, RequestStatus.SCHEDULED, PHYSICIAN, PATIENT);
        givenAppointment(id, AppointmentStatus.BOOKED, START);
        var failure = new IllegalStateException("Fictitious execution audit failure");
        doThrow(failure).when(audit).recordInCurrentTransaction(eq(PHYSICIAN_ACTOR), eq("CREATE"), anyString());

        assertThatThrownBy(() -> executions.registerExecution(id, DATA)).isSameAs(failure);
        assertThat(executions.getExecution(id)).isEmpty();
        verify(requests).markPerformed(id);
    }

    @Test
    void registerExecutionRejectsIneligibleAppointmentsAndInvalidData() {
        long id = 102;
        givenRequest(id, RequestStatus.PERFORMED, PHYSICIAN, PATIENT);
        givenAppointment(id, AppointmentStatus.BOOKED, START);
        assertRejection(id, ExecutionRejectedException.Reason.REQUEST_NOT_SCHEDULED);

        givenRequest(id, RequestStatus.SCHEDULED, PHYSICIAN, PATIENT);
        givenAppointment(id, AppointmentStatus.CANCELLED, START);
        assertRejection(id, ExecutionRejectedException.Reason.APPOINTMENT_CANCELLED);
        givenAppointment(id, AppointmentStatus.BOOKED, DATE.atTime(10, 1));
        assertRejection(id, ExecutionRejectedException.Reason.APPOINTMENT_NOT_STARTED);

        givenAppointment(id, AppointmentStatus.BOOKED, START);
        assertInvalidExecution(id, new ExecutionData(START, START, ROOM, ""), "actualEnd");
        assertInvalidExecution(id, new ExecutionData(DATE.atTime(10, 1), DATE.atTime(10, 2), ROOM, ""), "actualStart");
        assertInvalidExecution(id, new ExecutionData(START, DATE.atTime(10, 1), ROOM, ""), "actualEnd");
        assertInvalidExecution(id, new ExecutionData(START, START.plusMinutes(15), " ", ""), "roomOrEquipment");
        assertThat(executions.getExecution(id)).isEmpty();
        verifyNoInteractions(audit);
    }

    @Test
    void registerIncidentAppendsAbsenceAndGetExecutionReturnsIncidentsOldestFirst() {
        long id = 103;
        givenRequest(id, RequestStatus.SCHEDULED, PHYSICIAN, PATIENT);
        givenAppointment(id, AppointmentStatus.BOOKED, START);

        var execution = executions.registerExecution(id, DATA);
        givenRequest(id, RequestStatus.PERFORMED, PHYSICIAN, PATIENT);
        var later = executions.registerIncident(execution.id(),
                new IncidentData(IncidentType.TECHNICAL, START.plusMinutes(5), "Fictitious equipment check"));
        var earlier = executions.registerIncident(execution.id(), ABSENCE);
        assertThat(earlier.type()).isEqualTo(IncidentType.PATIENT_ABSENT);
        assertThat(earlier.executionId()).isEqualTo(execution.id());
        String resource = executionResource(id, execution.id()) + "/incident/";
        verify(audit).recordInCurrentTransaction(PHYSICIAN_ACTOR, "CREATE", resource + earlier.id());
        verify(audit).recordInCurrentTransaction(PHYSICIAN_ACTOR, "CREATE", resource + later.id());
        assertThat(executions.getExecution(id).orElseThrow().incidents()).containsExactly(earlier, later);
        givenRequest(id, RequestStatus.REPORTED, PHYSICIAN, PATIENT);
        assertThat(executions.getExecution(id).orElseThrow().incidents()).containsExactly(earlier, later);
        verify(requests).markPerformed(id);
    }

    @Test
    void registerIncidentRejectsMissingFieldsAndFutureTime() {
        long id = 104;
        givenRequest(id, RequestStatus.SCHEDULED, PHYSICIAN, PATIENT);
        givenAppointment(id, AppointmentStatus.BOOKED, START);
        var execution = executions.registerExecution(id, DATA);

        assertInvalidIncident(execution.id(), new IncidentData(null, START, "Fictitious incident"), "type");
        assertInvalidIncident(execution.id(), new IncidentData(IncidentType.TECHNICAL, START, " "), "description");
        assertInvalidIncident(execution.id(),
                new IncidentData(IncidentType.TECHNICAL, DATE.atTime(10, 1), "Fictitious incident"), "occurredAt");
        assertThat(executions.getExecution(id).orElseThrow().incidents()).isEmpty();
    }

    @Test
    void rejectsAnotherPhysiciansRequestAndDistinguishesMissingResources() {
        long id = 105;
        givenRequest(id, RequestStatus.SCHEDULED, PHYSICIAN, PATIENT);
        givenAppointment(id, AppointmentStatus.BOOKED, START);
        var execution = executions.registerExecution(id, DATA);

        givenRequest(id, RequestStatus.PERFORMED, "DEMO-PHYSICIAN-02", PATIENT);
        assertThatThrownBy(() -> executions.registerExecution(id, DATA)).isInstanceOf(ForbiddenOperationException.class);
        assertThatThrownBy(() -> executions.registerIncident(execution.id(), ABSENCE))
                .isInstanceOf(ForbiddenOperationException.class);
        assertThatThrownBy(() -> executions.getExecution(id)).isInstanceOf(ForbiddenOperationException.class);

        verify(requests, never()).findById(id);

        long unknown = 9999;
        assertThatThrownBy(() -> executions.registerExecution(unknown, DATA)).isInstanceOf(NotFoundException.class);
        givenAppointment(unknown, AppointmentStatus.BOOKED, START);
        assertThatThrownBy(() -> executions.registerExecution(unknown, DATA)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> executions.registerIncident(unknown, ABSENCE)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> executions.getExecution(unknown)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> executions.getPerformedOnForPatient(id)).isInstanceOf(ForbiddenOperationException.class);
    }

    @Test
    @WithMockUser(username = PATIENT, roles = "PATIENT")
    void patientDateLookupDistinguishesOwnPendingForeignAndUnknownRequests() {
        long own = 106;
        givenRequest(own, RequestStatus.SCHEDULED, PHYSICIAN, PATIENT);
        long foreign = 107;
        givenRequest(foreign, RequestStatus.PERFORMED, PHYSICIAN, OTHER_PATIENT);

        assertThat(executions.getPerformedOnForPatient(own)).isEmpty();
        assertThatThrownBy(() -> executions.getPerformedOnForPatient(foreign))
                .isInstanceOf(ForbiddenOperationException.class);
        verify(requests, never()).findById(foreign);
        verify(audit).record(new UserRef(PATIENT, PATIENT, Role.PATIENT), "READ",
                "patient/" + OTHER_PATIENT + "/request/" + foreign + "/execution", AuditResult.FAILURE);
        assertThatThrownBy(() -> executions.getPerformedOnForPatient(9999)).isInstanceOf(NotFoundException.class);
    }

    private static String executionResource(long requestId, long executionId) {
        return "patient/" + PATIENT + "/request/" + requestId + "/execution/" + executionId;
    }

    private void assertRejection(long appointmentId, ExecutionRejectedException.Reason reason) {
        assertThatExceptionOfType(ExecutionRejectedException.class)
                .isThrownBy(() -> executions.registerExecution(appointmentId, DATA))
                .satisfies(error -> assertThat(error.reason()).isEqualTo(reason));
    }

    private void assertInvalidExecution(long appointmentId, ExecutionData data, String field) {
        assertThatExceptionOfType(InvalidExecutionException.class)
                .isThrownBy(() -> executions.registerExecution(appointmentId, data))
                .satisfies(error -> assertThat(error.field()).isEqualTo(field));
    }

    private void assertInvalidIncident(long executionId, IncidentData data, String field) {
        assertThatExceptionOfType(InvalidExecutionException.class)
                .isThrownBy(() -> executions.registerIncident(executionId, data))
                .satisfies(error -> assertThat(error.field()).isEqualTo(field));
    }

    private void givenRequest(long id, RequestStatus status, String physicianId, String patientId) {
        when(requests.findOwnership(id)).thenReturn(Optional.of(new RequestOwnershipDto(id, patientId, physicianId, status)));
    }

    private void givenAppointment(long id, AppointmentStatus status, LocalDateTime startsAt) {
        var appointment = new AppointmentDto(id, id, PATIENT, "RX-THORAX",
                new SlotDto(ROOM, startsAt, startsAt.plusMinutes(15)), Instant.parse("2026-12-02T08:00:00Z"),
                status, Optional.empty());
        when(scheduling.findAppointmentForUpdate(id)).thenReturn(Optional.of(appointment));
    }
}
