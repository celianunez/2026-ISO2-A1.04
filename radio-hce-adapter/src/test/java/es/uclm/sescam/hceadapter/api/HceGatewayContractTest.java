package es.uclm.sescam.hceadapter.api;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Contract test of {@link IHceGateway} (CU-21-S): the behaviour its Javadoc promises, for any implementation.
 *
 * <p>It depends only on the {@code api} package, so the simulator and a future real adapter run the same tests (D-08):
 * each implementation extends this class and says how to build a reachable and an unreachable gateway, and which
 * identifier is known by it.
 */
public abstract class HceGatewayContractTest {

    /**
     * Returns a gateway whose HCE / admission system can be reached.
     *
     * @return the implementation under test, reachable
     */
    protected abstract IHceGateway reachableGateway();

    /**
     * Returns a gateway whose HCE / admission system cannot be reached.
     *
     * @return the implementation under test, unreachable
     */
    protected abstract IHceGateway unreachableGateway();

    /**
     * Returns an identifier that HCE knows.
     *
     * @return a known identifier
     */
    protected abstract String knownIdentifier();

    /**
     * Returns the patient that HCE has for {@link #knownIdentifier()}.
     *
     * @return the expected patient
     */
    protected abstract HcePatientDto knownPatient();

    /**
     * Returns an identifier that HCE does not know.
     *
     * @return an unknown identifier
     */
    protected abstract String unknownIdentifier();

    @Test
    void findPatientReturnsThePatientKnownByHce() {
        assertThat(reachableGateway().findPatient(knownIdentifier())).contains(knownPatient());
    }

    @Test
    void findPatientReturnsEmptyWhenThePatientIsNotInHce() {
        assertThat(reachableGateway().findPatient(unknownIdentifier())).isEmpty();
    }

    @Test
    void findPatientThrowsWhenHceCannotBeReached() {
        assertThatThrownBy(() -> unreachableGateway().findPatient(knownIdentifier()))
                .isInstanceOf(HceUnavailableException.class)
                .hasMessageContaining("cannot be reached");
    }

    @Test
    void getStatusReportsAvailabilityAndNeverFails() {
        HceStatusDto reachable = reachableGateway().getStatus();
        assertThat(reachable.available()).isTrue();
        assertThat(reachable.latestFailures()).isEmpty();

        HceStatusDto unreachable = unreachableGateway().getStatus();
        assertThat(unreachable.available()).isTrue();
        assertThat(unreachable.latestFailures()).isEmpty();
    }

    @Test
    void aFailureIsVisibleInTheStatusAfterAnUnavailableCall() {
        IHceGateway gateway = unreachableGateway();
        assertThatThrownBy(() -> gateway.findPatient(knownIdentifier()))
                .isInstanceOf(HceUnavailableException.class);

        HceStatusDto status = gateway.getStatus();
        assertThat(status.available()).isFalse();
        assertThat(status.latestFailures()).isNotEmpty();
        assertThat(status.latestFailures().get(0).operation()).isEqualTo("findPatient");
        assertThat(status.latestFailures().get(0).message()).doesNotContain(knownIdentifier());
    }
}
