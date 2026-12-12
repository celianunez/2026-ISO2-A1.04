package es.uclm.sescam.request.api;

import es.uclm.sescam.audit.api.AuditEntryDto;
import es.uclm.sescam.common.api.NotFoundException;
import es.uclm.sescam.request.RequestTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * CU-06-S test case 11: contract test of {@link IRequestService}. Every check uses only the {@code api} package and
 * follows the Javadoc of the interface, so it describes what the other modules (CU-13, CU-01, CU-26) can rely on.
 */
class RequestServiceContractTest extends RequestTestSupport {

    @Autowired
    private TransactionTemplate transaction;

    private RequestDto prescribe(String patientId, String priority) {
        return service.create(new NewRequestDto(patientId, TEST_TYPE, "Indication", "Justification", priority));
    }

    @Test
    @DisplayName("create: pending, prescribed by the current user, and readable by id")
    void createReturnsAPendingRequestOfTheCurrentPhysician() {
        authenticate(PHYSICIAN, "PHYSICIAN");

        RequestDto created = prescribe(PATIENT, "URGENT");

        assertThat(created.status()).isEqualTo(RequestStatus.PENDING_APPOINTMENT);
        assertThat(created.physicianId()).isEqualTo(PHYSICIAN);
        assertThat(created.createdAt()).isEqualTo(NOW);
        assertThat(service.findById(created.id())).contains(created);
    }

    @Test
    @DisplayName("create: only physicians")
    void createIsOnlyForPhysicians() {
        authenticate(ADMISSIONS, "ADMISSIONS");

        assertThatThrownBy(() -> prescribe(PATIENT, "URGENT")).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("create: InvalidRequestException names the wrong field")
    void createRejectsInvalidInputWithTheField() {
        authenticate(PHYSICIAN, "PHYSICIAN");

        assertThatThrownBy(() -> prescribe(INACTIVE_PATIENT, "URGENT"))
                .isInstanceOfSatisfying(InvalidRequestException.class, e -> assertThat(e.field()).isEqualTo("patientId"));
        assertThatThrownBy(() -> service.create(null))
                .isInstanceOfSatisfying(InvalidRequestException.class, e -> assertThat(e.field()).isEqualTo("patientId"));
    }

    @Test
    @DisplayName("find: newest first, and a physician only gets their own requests")
    void findReturnsTheRequestsOfThePhysicianNewestFirst() {
        authenticate(OTHER_PHYSICIAN, "PHYSICIAN");
        prescribe(PATIENT, "URGENT");
        authenticate(PHYSICIAN, "PHYSICIAN");
        RequestDto older = prescribe(PATIENT, "ROUTINE");
        RequestDto newer = prescribe(OTHER_PATIENT, "URGENT");

        assertThat(service.find(RequestFilter.all())).extracting(RequestDto::id).containsExactly(newer.id(), older.id());
        assertThat(service.find(null)).extracting(RequestDto::id).containsExactly(newer.id(), older.id());
        assertThat(service.find(new RequestFilter(PATIENT, null, null))).extracting(RequestDto::id)
                .containsExactly(older.id());
    }

    @Test
    @DisplayName("find: a module acting for admissions sees every request")
    void findWithoutThePhysicianRoleIsNotRestricted() {
        authenticate(PHYSICIAN, "PHYSICIAN");
        prescribe(PATIENT, "URGENT");
        authenticate(OTHER_PHYSICIAN, "PHYSICIAN");
        prescribe(PATIENT, "URGENT");
        authenticate(ADMISSIONS, "ADMISSIONS");

        assertThat(service.find(RequestFilter.all())).hasSize(2);
    }

    @Test
    @DisplayName("getPendingForScheduling: only pending, most urgent first, then the oldest")
    void pendingIsOrderedByUrgencyThenAge() {
        authenticate(PHYSICIAN, "PHYSICIAN");
        RequestDto routine = prescribe(PATIENT, "ROUTINE");
        RequestDto urgent = prescribe(OTHER_PATIENT, "URGENT");
        RequestDto scheduled = prescribe(PATIENT, "URGENT");
        authenticate(ADMISSIONS, "ADMISSIONS");
        service.markScheduled(scheduled.id());

        assertThat(service.getPendingForScheduling()).extracting(RequestDto::id)
                .containsExactly(urgent.id(), routine.id());
    }

    @Test
    @DisplayName("findById: empty for an unknown id")
    void findByIdOfAnUnknownRequestIsEmpty() {
        assertThat(service.findById(9_999L)).isEmpty();
    }

    @Test
    @DisplayName("markScheduled / markUnscheduled: legal moves change the status and are audited")
    void marksMoveTheRequestAndAreAudited() {
        authenticate(PHYSICIAN, "PHYSICIAN");
        RequestDto request = prescribe(PATIENT, "URGENT");
        authenticate(ADMISSIONS, "ADMISSIONS");

        service.markScheduled(request.id());
        assertThat(service.findById(request.id())).map(RequestDto::status).contains(RequestStatus.SCHEDULED);

        service.markUnscheduled(request.id());
        assertThat(service.findById(request.id())).map(RequestDto::status).contains(RequestStatus.PENDING_APPOINTMENT);

        List<String> actions = entriesOf(PATIENT).stream().map(AuditEntryDto::action).toList();
        assertThat(actions).contains("CREATE", "SCHEDULE", "UNSCHEDULE");
    }

    @Test
    @DisplayName("markScheduled / markUnscheduled: illegal moves and unknown ids are rejected")
    void marksRejectIllegalMovesAndUnknownIds() {
        authenticate(PHYSICIAN, "PHYSICIAN");
        RequestDto request = prescribe(PATIENT, "URGENT");
        authenticate(ADMISSIONS, "ADMISSIONS");

        assertThatThrownBy(() -> service.markUnscheduled(request.id()))
                .isInstanceOf(IllegalStatusTransitionException.class);
        service.markScheduled(request.id());
        assertThatThrownBy(() -> service.markScheduled(request.id()))
                .isInstanceOf(IllegalStatusTransitionException.class);
        assertThatThrownBy(() -> service.markScheduled(9_999L)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.markUnscheduled(9_999L)).isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("markPerformed / markReported: SCHEDULED → PERFORMED → REPORTED, audited; any other move is rejected")
    void performedAndReportedFollowTheLifeCycle() {
        authenticate(PHYSICIAN, "PHYSICIAN");
        RequestDto request = prescribe(PATIENT, "URGENT");

        assertThatThrownBy(() -> service.markPerformed(request.id()))
                .isInstanceOf(IllegalStatusTransitionException.class);
        authenticate(ADMISSIONS, "ADMISSIONS");
        service.markScheduled(request.id());
        authenticate(PHYSICIAN, "PHYSICIAN");
        assertThatThrownBy(() -> service.markReported(request.id()))
                .isInstanceOf(IllegalStatusTransitionException.class);

        service.markPerformed(request.id());
        assertThat(service.findById(request.id())).map(RequestDto::status).contains(RequestStatus.PERFORMED);
        assertThatThrownBy(() -> service.markPerformed(request.id()))
                .isInstanceOf(IllegalStatusTransitionException.class);

        service.markReported(request.id());
        assertThat(service.findById(request.id())).map(RequestDto::status).contains(RequestStatus.REPORTED);
        assertThatThrownBy(() -> service.markReported(request.id()))
                .isInstanceOf(IllegalStatusTransitionException.class);

        assertThat(entriesOf(PATIENT)).extracting(AuditEntryDto::action).contains("PERFORM", "REPORT");
        assertThatThrownBy(() -> service.markPerformed(9_999L)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.markReported(9_999L)).isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("markPerformed joins the caller's transaction: a rollback of the caller undoes it")
    void markPerformedJoinsTheTransactionOfTheCaller() {
        authenticate(PHYSICIAN, "PHYSICIAN");
        RequestDto request = prescribe(PATIENT, "URGENT");
        authenticate(ADMISSIONS, "ADMISSIONS");
        service.markScheduled(request.id());
        authenticate(PHYSICIAN, "PHYSICIAN");

        transaction.executeWithoutResult(status -> {
            service.markPerformed(request.id());
            status.setRollbackOnly();
        });

        assertThat(service.findById(request.id())).map(RequestDto::status).contains(RequestStatus.SCHEDULED);
        assertThat(entriesOf(PATIENT)).extracting(AuditEntryDto::action).doesNotContain("PERFORM");
    }

    @Test
    @DisplayName("markScheduled joins the caller's transaction: a rollback of the caller undoes it")
    void markScheduledJoinsTheTransactionOfTheCaller() {
        authenticate(PHYSICIAN, "PHYSICIAN");
        RequestDto request = prescribe(PATIENT, "URGENT");
        authenticate(ADMISSIONS, "ADMISSIONS");

        transaction.executeWithoutResult(status -> {
            service.markScheduled(request.id());
            status.setRollbackOnly();
        });

        assertThat(service.findById(request.id())).map(RequestDto::status).contains(RequestStatus.PENDING_APPOINTMENT);
        assertThat(entriesOf(PATIENT)).extracting(AuditEntryDto::action).doesNotContain("SCHEDULE");
    }

    @Test
    @DisplayName("findMyRequestsAsPatient: the patient of the session, newest prescription first, whoever prescribed")
    void findMyRequestsAsPatientIgnoresThePhysicianFilter() {
        authenticate(OTHER_PHYSICIAN, "PHYSICIAN");
        RequestDto older = prescribe(PATIENT, "ROUTINE");
        authenticate(PHYSICIAN, "PHYSICIAN");
        prescribe(OTHER_PATIENT, "URGENT");
        RequestDto newer = prescribe(PATIENT, "URGENT");
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(PATIENT, "",
                AuthorityUtils.createAuthorityList("ROLE_PATIENT", "ROLE_PHYSICIAN")));

        assertThat(service.findMyRequestsAsPatient()).extracting(RequestDto::id)
                .containsExactly(newer.id(), older.id());
        authenticate(PHYSICIAN, "PHYSICIAN");
        assertThatThrownBy(() -> service.findMyRequestsAsPatient()).isInstanceOf(AccessDeniedException.class);
    }
}
