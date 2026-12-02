package es.uclm.sescam.request;

import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.request.api.NewRequestDto;
import es.uclm.sescam.request.api.RequestStatus;
import es.uclm.sescam.request.domain.DiagnosticRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;

/** CU-06-S test case 10: the request and its audit entry are written in one transaction. */
class RequestAuditRollbackTest extends RequestTestSupport {

    @MockitoBean
    private IAuditService failingAudit;

    private RuntimeException failure;

    @BeforeEach
    void simulateAuditFailure() {
        failure = new IllegalStateException("Simulated audit failure");
        doThrow(failure).when(failingAudit).recordInCurrentTransaction(any(), anyString(), anyString());
    }

    @Test
    @DisplayName("10 if the audit fails, the request is not saved")
    void rollsBackTheCreation() {
        authenticate(PHYSICIAN, "PHYSICIAN");

        assertThatThrownBy(() -> service.create(new NewRequestDto(PATIENT, TEST_TYPE, "Indication", "Justification",
                "URGENT"))).isSameAs(failure);
        assertThat(requests.count()).isZero();
    }

    @Test
    @DisplayName("10b if the audit fails, the change of status is rolled back")
    void rollsBackTheChangeOfStatus() {
        DiagnosticRequest request = store(PATIENT, "URGENT", PHYSICIAN, NOW, false);
        authenticate(ADMISSIONS, "ADMISSIONS");

        assertThatThrownBy(() -> service.markScheduled(request.getId())).isSameAs(failure);
        assertThat(requests.findById(request.getId())).map(DiagnosticRequest::getStatus)
                .contains(RequestStatus.PENDING_APPOINTMENT);
    }
}
