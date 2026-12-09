package es.uclm.sescam.execution;

import es.uclm.sescam.audit.api.AuditResult;
import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.common.api.ForbiddenOperationException;
import es.uclm.sescam.common.api.NotFoundException;
import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.common.api.UserRef;
import es.uclm.sescam.execution.api.IExecutionService;
import es.uclm.sescam.execution.domain.Execution;
import es.uclm.sescam.execution.infrastructure.ExecutionRepository;
import es.uclm.sescam.execution.infrastructure.IncidentRepository;
import es.uclm.sescam.request.api.IRequestService;
import es.uclm.sescam.request.api.RequestDto;
import es.uclm.sescam.request.api.RequestStatus;
import es.uclm.sescam.scheduling.api.ISchedulingService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@code IExecutionService.getPerformedOnForPatient} (D-58): the day a test was performed, for the history of the
 * patient of the session (CU-03). Added by the iteration 5 contracts (#216), with the configuration of
 * {@link ExecutionsTest}.
 */
@SpringBootTest(classes = ExecutionsTest.TestApplication.class, properties = {
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "spring.jpa.open-in-view=false"
})
class ExecutionDateForPatientTest {

    private static final String PATIENT = "DEMO-PATIENT-001";
    private static final String OTHER_PATIENT = "DEMO-PATIENT-002";
    private static final long REQUEST_ID = 41;
    private static final UserRef ACTOR = new UserRef(PATIENT, PATIENT, Role.PATIENT);
    private static final String RESOURCE = "patient/" + PATIENT + "/request/" + REQUEST_ID + "/execution";

    @Autowired private IExecutionService service;
    @Autowired private ExecutionRepository executions;
    @Autowired private IncidentRepository incidents;
    @MockitoBean private IRequestService requests;
    @MockitoBean private ISchedulingService scheduling;
    @MockitoBean private IAuditService audit;

    @BeforeEach
    void ownRequest() {
        incidents.deleteAll();
        executions.deleteAll();
        when(requests.findById(REQUEST_ID)).thenReturn(Optional.of(new RequestDto(REQUEST_ID, PATIENT, "RX-THORAX",
                "Persistent cough", "Rule out pneumonia", "ROUTINE", RequestStatus.PERFORMED, "DEMO-PHYSICIAN-01",
                Instant.parse("2026-12-01T08:00:00Z"))));
    }

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    private static void signInAs(String user, String role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user, "n/a",
                AuthorityUtils.createAuthorityList("ROLE_" + role)));
    }

    private long recorded(LocalDateTime actualStart) {
        return executions.saveAndFlush(Execution.record(REQUEST_ID, 7, actualStart, actualStart.plusMinutes(15),
                "RX-1", "", "DEMO-PHYSICIAN-01", Instant.parse("2026-12-07T09:00:00Z"))).getId();
    }

    @Test
    @DisplayName("the patient gets the day of the actual start of their test, and the read is audited")
    void returnsTheDayOfTheActualStart() {
        long id = recorded(LocalDateTime.parse("2026-12-06T23:40:00"));
        signInAs(PATIENT, "PATIENT");

        assertThat(service.getPerformedOnForPatient(REQUEST_ID)).contains(LocalDate.of(2026, 12, 6));
        verify(audit).record(ACTOR, "READ", RESOURCE + "/" + id);
    }

    @Test
    @DisplayName("a request of the patient without an execution gives empty and audits nothing")
    void aRequestWithoutExecutionIsEmpty() {
        signInAs(PATIENT, "PATIENT");

        assertThat(service.getPerformedOnForPatient(REQUEST_ID)).isEmpty();
        verify(audit, never()).record(any(), anyString(), anyString());
    }

    @Test
    @DisplayName("a request of another patient: 403, the denied access audited, nothing returned")
    void deniesTheRequestOfAnotherPatient() {
        recorded(LocalDateTime.parse("2026-12-06T10:00:00"));
        signInAs(OTHER_PATIENT, "PATIENT");

        assertThatThrownBy(() -> service.getPerformedOnForPatient(REQUEST_ID))
                .isInstanceOf(ForbiddenOperationException.class);
        verify(audit).record(new UserRef(OTHER_PATIENT, OTHER_PATIENT, Role.PATIENT), "READ", RESOURCE,
                AuditResult.FAILURE);
    }

    @Test
    @DisplayName("an unknown request is 404")
    void anUnknownRequestIsNotFound() {
        signInAs(PATIENT, "PATIENT");

        assertThatThrownBy(() -> service.getPerformedOnForPatient(999L)).isInstanceOf(NotFoundException.class);
    }

    @ParameterizedTest(name = "a user with role {0} is denied, also the physician of the request")
    @ValueSource(strings = {"PHYSICIAN", "ADMISSIONS", "ADMINISTRATOR"})
    void onlyPatients(String role) {
        recorded(LocalDateTime.parse("2026-12-06T10:00:00"));
        signInAs("DEMO-PHYSICIAN-01", role);

        assertThatThrownBy(() -> service.getPerformedOnForPatient(REQUEST_ID))
                .isInstanceOf(ForbiddenOperationException.class);
    }
}
