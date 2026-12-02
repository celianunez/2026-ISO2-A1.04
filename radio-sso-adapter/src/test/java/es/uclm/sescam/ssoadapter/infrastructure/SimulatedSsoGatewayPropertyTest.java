package es.uclm.sescam.ssoadapter.infrastructure;

import es.uclm.sescam.ssoadapter.api.ISsoGateway;
import es.uclm.sescam.ssoadapter.api.SsoUnavailableException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies that the legacy property still selects the unavailable mode at application startup.
 */
@SpringJUnitConfig(SimulatedSsoGatewayPropertyTest.Config.class)
@TestPropertySource(properties = {
        "radio.sso.simulator.mode=up",
        "radio.sso.simulator.down=true"
})
class SimulatedSsoGatewayPropertyTest {

    @Autowired
    private ISsoGateway gateway;

    @Test
    void legacyDownPropertySelectsUnavailableMode() {
        assertThatThrownBy(() -> gateway.authenticate("token-DEMO-PATIENT-001"))
                .isInstanceOf(SsoUnavailableException.class)
                .hasMessage(SimulatedSsoGateway.UNAVAILABLE_MESSAGE);
    }

    @Configuration(proxyBeanMethods = false)
    @Import(SimulatedSsoGateway.class)
    static class Config {
    }
}
