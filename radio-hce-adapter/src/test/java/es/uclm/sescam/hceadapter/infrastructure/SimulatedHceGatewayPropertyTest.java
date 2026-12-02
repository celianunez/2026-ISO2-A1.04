package es.uclm.sescam.hceadapter.infrastructure;

import es.uclm.sescam.hceadapter.api.HceStatusDto;
import es.uclm.sescam.hceadapter.api.HceUnavailableException;
import es.uclm.sescam.hceadapter.api.IHceGateway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies that the legacy property still selects the unavailable mode at application startup.
 */
@SpringJUnitConfig(SimulatedHceGatewayPropertyTest.Config.class)
@TestPropertySource(properties = {
        "radio.hce.simulator.mode=up",
        "radio.hce.simulator.down=true"
})
class SimulatedHceGatewayPropertyTest {

    @Autowired
    private IHceGateway gateway;

    @Test
    void legacyDownPropertySelectsUnavailableMode() {
        assertThatThrownBy(() -> gateway.findPatient("DEMO-PATIENT-001"))
                .isInstanceOf(HceUnavailableException.class)
                .hasMessage(SimulatedHceGateway.UNAVAILABLE_MESSAGE);

        HceStatusDto status = gateway.getStatus();
        assertThat(status.available()).isFalse();
        assertThat(status.latestFailures()).hasSize(1);
        assertThat(status.latestFailures().get(0).message()).isEqualTo(SimulatedHceGateway.UNAVAILABLE_MESSAGE);
    }

    @Configuration(proxyBeanMethods = false)
    @Import(SimulatedHceGateway.class)
    static class Config {
    }
}
