package es.uclm.sescam.notification.infrastructure;

import es.uclm.sescam.notification.application.ChannelUnavailableException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The simulated email channel and its failure mode (E1 of CU-02). */
class EmailChannelStubTest {

    @Test
    @DisplayName("when it is up, a delivery only logs and succeeds")
    void upDelivers() {
        assertThatCode(() -> new EmailChannelStub(false).send("DEMO-PATIENT-001", "Reminder"))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("with radio.notification.email.down=true every delivery fails")
    void downFails() {
        assertThatThrownBy(() -> new EmailChannelStub(true).send("DEMO-PATIENT-001", "Reminder"))
                .isInstanceOf(ChannelUnavailableException.class);
    }
}
