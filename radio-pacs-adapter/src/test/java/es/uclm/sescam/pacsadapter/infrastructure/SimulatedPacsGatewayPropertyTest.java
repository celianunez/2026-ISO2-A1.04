package es.uclm.sescam.pacsadapter.infrastructure;

import es.uclm.sescam.pacsadapter.api.IPacsGateway;
import es.uclm.sescam.pacsadapter.api.PacsUnavailableException;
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
@SpringJUnitConfig(SimulatedPacsGatewayPropertyTest.Config.class)
@TestPropertySource(properties = {
        "radio.pacs.simulator.mode=up",
        "radio.pacs.simulator.down=true"
})
class SimulatedPacsGatewayPropertyTest {

    @Autowired
    private IPacsGateway gateway;

    @Test
    void legacyDownPropertySelectsUnavailableMode() {
        assertThatThrownBy(() -> gateway.findStudies(1L))
                .isInstanceOf(PacsUnavailableException.class)
                .hasMessageContaining("cannot be reached");
    }

    @Configuration
    @Import(SimulatedPacsGateway.class)
    static class Config {
    }
}
