package es.uclm.sescam.patient;

import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.patient.api.PatientDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;

class PatientAuditRollbackTest extends PatientTestSupport {

    private static final String ID_FOR_ROLLBACK = "DEMO-PATIENT-020";
    private static final String UPDATED = "Demo Corrected Name";

    @MockitoBean
    private IAuditService failingAudit;

    private RuntimeException failure;

    @BeforeEach
    void simulateAuditFailure() {
        authenticate(ADMISSIONS, "ADMISSIONS");
        failure = new IllegalStateException("Simulated audit failure");
        doThrow(failure).when(failingAudit).recordInCurrentTransaction(any(), anyString(), anyString());
    }

    @Test
    @DisplayName("T-32 audit failure propagates and rolls back registration")
    void rollsBackRegistration() {
        assertThatThrownBy(() -> service.register(ID_FOR_ROLLBACK, data(NAME))).isSameAs(failure);
        assertThat(patients.existsById(ID_FOR_ROLLBACK)).isFalse();
    }

    @Test
    @DisplayName("T-33 audit failure rolls back the updated data")
    void rollsBackUpdate() {
        storePatient(ID_FOR_ROLLBACK, true);
        PatientDto before = patients.findById(ID_FOR_ROLLBACK).orElseThrow().toDto();

        assertThatThrownBy(() -> service.update(ID_FOR_ROLLBACK, data(UPDATED))).isSameAs(failure);
        assertThat(patients.findById(ID_FOR_ROLLBACK).orElseThrow().toDto()).isEqualTo(before);
    }

    @Test
    @DisplayName("T-34 audit failure rolls back deactivation")
    void rollsBackDeactivation() {
        storePatient(ID_FOR_ROLLBACK, true);

        assertThatThrownBy(() -> service.deactivate(ID_FOR_ROLLBACK)).isSameAs(failure);
        assertThat(patients.findById(ID_FOR_ROLLBACK).orElseThrow().toDto().active()).isTrue();
    }
}
