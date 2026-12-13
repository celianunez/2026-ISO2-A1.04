package es.uclm.sescam.request;

import es.uclm.sescam.audit.api.AuditEntryDto;
import es.uclm.sescam.audit.api.AuditResult;
import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.request.api.RequestOwnershipDto;
import es.uclm.sescam.request.api.RequestStatus;
import es.uclm.sescam.request.domain.DiagnosticRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/** #241, D-67: the unaudited ownership lookup and the role of a request read, with the real {@code RequestService}. */
class RequestOwnershipTest extends RequestTestSupport {

    @Test
    @DisplayName("a denied access checked with findOwnership leaves no READ of the request; an allowed one leaves one")
    void theOwnershipLookupIsNotAuditedAndFindByIdIs() {
        DiagnosticRequest request = store(PATIENT, "ROUTINE", PHYSICIAN, NOW, true);
        authenticate(OTHER_PHYSICIAN, "PHYSICIAN");

        // A caller that denies the access only looked at the ownership: the log has no READ of the request.
        assertThat(service.findOwnership(request.getId())).contains(new RequestOwnershipDto(request.getId(), PATIENT,
                PHYSICIAN, RequestStatus.SCHEDULED));
        assertThat(entriesOf(PATIENT)).isEmpty();

        // A caller that allows the access reads the request: one successful READ by that user.
        authenticate(PHYSICIAN, "PHYSICIAN");
        assertThat(service.findOwnership(request.getId())).map(RequestOwnershipDto::physicianId).contains(PHYSICIAN);
        assertThat(service.findById(request.getId())).isPresent();
        assertThat(entriesOf(PATIENT)).singleElement().satisfies(entry -> {
            assertThat(entry.action()).isEqualTo("READ");
            assertThat(entry.result()).isEqualTo(AuditResult.SUCCESS);
            assertThat(entry.userId()).isEqualTo(PHYSICIAN);
            assertThat(entry.role()).contains(Role.PHYSICIAN);
        });
    }

    @Test
    @DisplayName("findOwnership of an unknown request is empty")
    void anUnknownRequestHasNoOwnership() {
        assertThat(service.findOwnership(9_999L)).isEmpty();
    }

    @Test
    @DisplayName("the patient reading their own request is recorded as PATIENT, also with the physician role (D-59)")
    void thePatientReadsAsPatientInAMixedSession() {
        DiagnosticRequest own = store(PATIENT, "ROUTINE", OTHER_PHYSICIAN, NOW, false);
        DiagnosticRequest other = store(OTHER_PATIENT, "ROUTINE", PATIENT, NOW, false);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(PATIENT, "",
                AuthorityUtils.createAuthorityList("ROLE_PATIENT", "ROLE_PHYSICIAN")));

        service.findById(own.getId());
        service.findById(other.getId());

        assertThat(entriesOf(PATIENT)).extracting(AuditEntryDto::role).containsExactly(Optional.of(Role.PATIENT));
        // A request of another patient is not theirs as a patient: it is read with the physician role.
        assertThat(entriesOf(OTHER_PATIENT)).extracting(AuditEntryDto::role).containsExactly(Optional.of(Role.PHYSICIAN));
    }
}
