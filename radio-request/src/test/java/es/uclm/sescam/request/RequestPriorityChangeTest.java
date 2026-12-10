package es.uclm.sescam.request;

import es.uclm.sescam.audit.api.AuditEntryDto;
import es.uclm.sescam.common.api.NotFoundException;
import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.request.api.InvalidRequestException;
import es.uclm.sescam.request.api.RequestDto;
import es.uclm.sescam.request.domain.DiagnosticRequest;
import es.uclm.sescam.request.domain.PriorityChange;
import es.uclm.sescam.request.infrastructure.PriorityChangeRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** {@code IRequestService.changePriority} for CU-15 (iteration 5 contracts, D-54). */
class RequestPriorityChangeTest extends RequestTestSupport {

    @Autowired
    private PriorityChangeRepository priorityChanges;

    @Test
    @DisplayName("admissions changes the priority: stored, kept with its justification, audited, and the list reorders")
    void changesThePriorityOfAPendingRequest() {
        DiagnosticRequest routine = store(PATIENT, "ROUTINE", PHYSICIAN, NOW.minusSeconds(200), false);
        DiagnosticRequest urgent = store(OTHER_PATIENT, "URGENT", PHYSICIAN, NOW.minusSeconds(100), false);
        authenticate(ADMISSIONS, "ADMISSIONS");

        RequestDto changed = service.changePriority(routine.getId(), "urgent", "Worsening symptoms");

        assertThat(changed.priority()).isEqualTo("URGENT");
        assertThat(service.getPendingForScheduling()).extracting(RequestDto::id)
                .containsExactly(routine.getId(), urgent.getId());
        List<PriorityChange> history = priorityChanges.findByRequestIdOrderByChangedAtAscIdAsc(routine.getId());
        assertThat(history).singleElement().satisfies(change -> {
            assertThat(change.getPreviousPriority()).isEqualTo("ROUTINE");
            assertThat(change.getNewPriority()).isEqualTo("URGENT");
            assertThat(change.getJustification()).isEqualTo("Worsening symptoms");
            assertThat(change.getChangedBy()).isEqualTo(ADMISSIONS);
        });
        assertThat(entriesOf(PATIENT)).filteredOn(entry -> entry.action().equals("CHANGE_PRIORITY"))
                .singleElement().satisfies(entry -> {
                    assertThat(entry.userId()).isEqualTo(ADMISSIONS);
                    assertThat(entry.role()).contains(Role.ADMISSIONS);
                    assertThat(entry.resource()).isEqualTo("patient/" + PATIENT + "/request/" + routine.getId());
                });
    }

    @ParameterizedTest(name = "a blank justification ''{0}'' is rejected and nothing changes")
    @ValueSource(strings = {"", "   "})
    void rejectsABlankJustification(String justification) {
        DiagnosticRequest request = store(PATIENT, "ROUTINE", PHYSICIAN, NOW, false);
        authenticate(ADMISSIONS, "ADMISSIONS");

        assertThatThrownBy(() -> service.changePriority(request.getId(), "URGENT", justification))
                .isInstanceOfSatisfying(InvalidRequestException.class,
                        e -> assertThat(e.field()).isEqualTo("justification"));
        assertUnchanged(request, "ROUTINE");
    }

    @Test
    @DisplayName("a priority that is not configured is rejected and nothing changes")
    void rejectsAnUnknownLevel() {
        DiagnosticRequest request = store(PATIENT, "ROUTINE", PHYSICIAN, NOW, false);
        authenticate(ADMISSIONS, "ADMISSIONS");

        assertThatThrownBy(() -> service.changePriority(request.getId(), "SOON", "Because"))
                .isInstanceOfSatisfying(InvalidRequestException.class, e -> assertThat(e.field()).isEqualTo("priority"));
        assertUnchanged(request, "ROUTINE");
    }

    @Test
    @DisplayName("a request that is no longer waiting for an appointment is rejected and nothing changes")
    void rejectsARequestThatIsNotPending() {
        DiagnosticRequest scheduled = store(PATIENT, "ROUTINE", PHYSICIAN, NOW, true);
        authenticate(ADMISSIONS, "ADMISSIONS");

        assertThatThrownBy(() -> service.changePriority(scheduled.getId(), "URGENT", "Because"))
                .isInstanceOfSatisfying(InvalidRequestException.class, e -> assertThat(e.field()).isEqualTo("status"));
        assertUnchanged(scheduled, "ROUTINE");
    }

    @Test
    @DisplayName("an unknown request is NotFoundException")
    void anUnknownRequestIsNotFound() {
        authenticate(ADMISSIONS, "ADMISSIONS");

        assertThatThrownBy(() -> service.changePriority(9_999L, "URGENT", "Because"))
                .isInstanceOf(NotFoundException.class);
    }

    @ParameterizedTest(name = "a user with role {0} cannot change a priority")
    @ValueSource(strings = {"PHYSICIAN", "PATIENT", "ADMINISTRATOR"})
    void onlyAdmissionsChangesPriorities(String role) {
        DiagnosticRequest request = store(PATIENT, "ROUTINE", PHYSICIAN, NOW, false);
        authenticate("someone", role);

        assertThatThrownBy(() -> service.changePriority(request.getId(), "URGENT", "Because"))
                .isInstanceOf(AccessDeniedException.class);
        assertUnchanged(request, "ROUTINE");
    }

    private void assertUnchanged(DiagnosticRequest request, String priority) {
        assertThat(requests.findById(request.getId())).map(DiagnosticRequest::getPriority).contains(priority);
        assertThat(priorityChanges.findByRequestIdOrderByChangedAtAscIdAsc(request.getId())).isEmpty();
        assertThat(entriesOf(request.getPatientId())).extracting(AuditEntryDto::action)
                .doesNotContain("CHANGE_PRIORITY");
    }
}
