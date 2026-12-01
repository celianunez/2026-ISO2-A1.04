package es.uclm.sescam.hceadapter.infrastructure;

import es.uclm.sescam.hceadapter.api.HcePatientDto;
import es.uclm.sescam.hceadapter.api.HceStatusDto;
import es.uclm.sescam.hceadapter.api.HceUnavailableException;
import es.uclm.sescam.hceadapter.api.IHceGateway;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests of the HCE simulator (CU-21-S).
 */
class SimulatedHceGatewayTest {

    @Test
    void returnsFictitiousPatientsByIdentifier() {
        IHceGateway gateway = new SimulatedHceGateway(false);

        assertThat(gateway.findPatient("DEMO-PATIENT-001")).contains(new HcePatientDto(
                "DEMO-PATIENT-001", "Demo Patient One", LocalDate.of(1980, 1, 1), "female",
                "1 Example Street", "600000001"));
        assertThat(gateway.findPatient("DEMO-PATIENT-002")).contains(new HcePatientDto(
                "DEMO-PATIENT-002", "Demo Patient Two", LocalDate.of(1975, 5, 20), "male",
                "2 Example Street", "600000002"));
    }

    @Test
    void returnsEmptyForBlankOrUnknownIdentifier() {
        IHceGateway gateway = new SimulatedHceGateway(false);

        assertThat(gateway.findPatient(null)).isEmpty();
        assertThat(gateway.findPatient("")).isEmpty();
        assertThat(gateway.findPatient("   ")).isEmpty();
        assertThat(gateway.findPatient("NOT-THERE")).isEmpty();
    }

    @Test
    void blankIdentifierDoesNotChangeStatus() {
        IHceGateway gateway = new SimulatedHceGateway(true);

        assertThat(gateway.findPatient(null)).isEmpty();
        assertThat(gateway.findPatient("")).isEmpty();
        assertThat(gateway.findPatient("   ")).isEmpty();

        HceStatusDto status = gateway.getStatus();
        assertThat(status.available()).isTrue();
        assertThat(status.latestFailures()).isEmpty();
    }

    @Test
    void throwsAndRecordsFailureWhenDown() {
        IHceGateway gateway = new SimulatedHceGateway(true);

        assertThatThrownBy(() -> gateway.findPatient("DEMO-PATIENT-001"))
                .isInstanceOf(HceUnavailableException.class);

        HceStatusDto status = gateway.getStatus();
        assertThat(status.available()).isFalse();
        assertThat(status.latestFailures()).hasSize(1);
        assertThat(status.latestFailures().get(0).operation()).isEqualTo("findPatient");
        assertThat(status.latestFailures().get(0).message()).contains("cannot be reached");
    }

    @Test
    void getStatusStartsAvailableWithNoFailures() {
        IHceGateway gateway = new SimulatedHceGateway(false);
        HceStatusDto status = gateway.getStatus();
        assertThat(status.available()).isTrue();
        assertThat(status.latestFailures()).isEmpty();
    }
}
