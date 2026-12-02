package es.uclm.sescam.hceadapter.infrastructure;

import es.uclm.sescam.hceadapter.api.HcePatientDto;
import es.uclm.sescam.hceadapter.api.HceStatusDto;
import es.uclm.sescam.hceadapter.api.HceUnavailableException;
import es.uclm.sescam.hceadapter.api.IHceGateway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests of the HCE simulator (CU-21-S).
 */
class SimulatedHceGatewayTest {

    @Test
    void returnsFictitiousPatientsByIdentifier() {
        IHceGateway gateway = new SimulatedHceGateway("up", false);

        assertThat(gateway.findPatient("DEMO-PATIENT-001")).contains(new HcePatientDto(
                "DEMO-PATIENT-001", "Demo Patient One", LocalDate.of(1980, 1, 1), "female",
                "1 Example Street", "600000001"));
        assertThat(gateway.findPatient("DEMO-PATIENT-002")).contains(new HcePatientDto(
                "DEMO-PATIENT-002", "Demo Patient Two", LocalDate.of(1975, 5, 20), "male",
                "2 Example Street", "600000002"));
    }

    @Test
    void returnsEmptyForBlankOrUnknownIdentifier() {
        IHceGateway gateway = new SimulatedHceGateway("up", false);

        assertThat(gateway.findPatient(null)).isEmpty();
        assertThat(gateway.findPatient("")).isEmpty();
        assertThat(gateway.findPatient("   ")).isEmpty();
        assertThat(gateway.findPatient("NOT-THERE")).isEmpty();
    }

    @Test
    void blankIdentifierDoesNotChangeStatus() {
        IHceGateway gateway = new SimulatedHceGateway("unavailable", false);

        assertThat(gateway.findPatient(null)).isEmpty();
        assertThat(gateway.findPatient("")).isEmpty();
        assertThat(gateway.findPatient("   ")).isEmpty();

        HceStatusDto status = gateway.getStatus();
        assertThat(status.available()).isTrue();
        assertThat(status.latestFailures()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
            "unavailable, The HCE / admission system cannot be reached",
            "timeout, The HCE / admission system did not answer in time",
            "error, The HCE / admission system returned an invalid answer"
    })
    void throwsAndRecordsFailureForEachConfiguredMode(String mode, String message) {
        IHceGateway gateway = new SimulatedHceGateway(mode, false);

        assertThatThrownBy(() -> gateway.findPatient("DEMO-PATIENT-001"))
                .isInstanceOf(HceUnavailableException.class)
                .hasMessage(message);

        HceStatusDto status = gateway.getStatus();
        assertThat(status.available()).isFalse();
        assertThat(status.latestFailures()).hasSize(1);
        assertThat(status.latestFailures().get(0).operation()).isEqualTo("findPatient");
        assertThat(status.latestFailures().get(0).message()).isEqualTo(message);
    }

    @Test
    void getStatusStartsAvailableWithNoFailures() {
        IHceGateway gateway = new SimulatedHceGateway("up", false);
        HceStatusDto status = gateway.getStatus();
        assertThat(status.available()).isTrue();
        assertThat(status.latestFailures()).isEmpty();
    }

    @Test
    void rejectsAnUnsupportedModeAtStartup() {
        assertThatThrownBy(() -> new SimulatedHceGateway("timout", false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("timout");
    }
}
