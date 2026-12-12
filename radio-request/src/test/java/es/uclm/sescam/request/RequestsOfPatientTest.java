package es.uclm.sescam.request;

import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.request.api.RequestDto;
import es.uclm.sescam.request.domain.DiagnosticRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** {@code IRequestService.findMyRequestsAsPatient} for CU-03 (D-59). */
class RequestsOfPatientTest extends RequestTestSupport {

    @Test
    @DisplayName("the patient gets their own requests, newest first, whoever prescribed them, each read audited")
    void returnsTheRequestsOfThePatientOfTheSession() {
        DiagnosticRequest older = store(PATIENT, "ROUTINE", PHYSICIAN, NOW.minusSeconds(200), false);
        DiagnosticRequest newer = store(PATIENT, "URGENT", OTHER_PHYSICIAN, NOW.minusSeconds(100), true);
        store(OTHER_PATIENT, "ROUTINE", PHYSICIAN, NOW, false);
        authenticate(PATIENT, "PATIENT");

        assertThat(service.findMyRequestsAsPatient()).extracting(RequestDto::id)
                .containsExactly(newer.getId(), older.getId());
        assertThat(entriesOf(PATIENT)).filteredOn(entry -> entry.action().equals("READ")).hasSize(2)
                .allSatisfy(entry -> {
                    assertThat(entry.userId()).isEqualTo(PATIENT);
                    assertThat(entry.role()).contains(Role.PATIENT);
                });
        assertThat(entriesOf(OTHER_PATIENT)).isEmpty();
    }

    @Test
    @DisplayName("a patient who is also a physician sees the tests prescribed by another physician (#209)")
    void thePhysicianFilterDoesNotApplyToAPatientWhoIsAlsoAPhysician() {
        DiagnosticRequest byOther = store(PATIENT, "ROUTINE", OTHER_PHYSICIAN, NOW.minusSeconds(100), false);
        DiagnosticRequest byThemself = store(PATIENT, "ROUTINE", PATIENT, NOW, false);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(PATIENT, "",
                AuthorityUtils.createAuthorityList("ROLE_PATIENT", "ROLE_PHYSICIAN")));

        assertThat(service.findMyRequestsAsPatient()).extracting(RequestDto::id)
                .containsExactly(byThemself.getId(), byOther.getId());
        assertThat(entriesOf(PATIENT)).filteredOn(entry -> entry.action().equals("READ"))
                .allSatisfy(entry -> assertThat(entry.role()).contains(Role.PATIENT));
    }

    @Test
    @DisplayName("a patient without requests gets an empty list")
    void aPatientWithoutRequestsGetsAnEmptyList() {
        store(OTHER_PATIENT, "ROUTINE", PHYSICIAN, NOW, false);
        authenticate(PATIENT, "PATIENT");

        assertThat(service.findMyRequestsAsPatient()).isEmpty();
    }

    @ParameterizedTest(name = "a user with role {0} and no patient role cannot use it")
    @ValueSource(strings = {"PHYSICIAN", "ADMISSIONS", "ADMINISTRATOR"})
    void onlyThePatientRole(String role) {
        store(PATIENT, "ROUTINE", PHYSICIAN, NOW, false);
        authenticate(PATIENT, role);

        assertThatThrownBy(() -> service.findMyRequestsAsPatient()).isInstanceOf(AccessDeniedException.class);
    }
}
