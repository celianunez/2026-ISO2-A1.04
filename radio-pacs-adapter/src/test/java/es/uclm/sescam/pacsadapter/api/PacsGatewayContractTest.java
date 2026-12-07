package es.uclm.sescam.pacsadapter.api;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Contract test of {@link IPacsGateway} (CU-24-S): the behaviour its Javadoc promises, for any implementation.
 *
 * <p>It depends only on the {@code api} package, so the simulator and a future real adapter run the same tests (D-08):
 * each implementation extends this class and says how to build a reachable and an unreachable gateway, and which
 * request and study are known by it.
 */
public abstract class PacsGatewayContractTest {

    /**
     * Returns a gateway whose RIS/PACS can be reached.
     *
     * @return the implementation under test, reachable
     */
    protected abstract IPacsGateway reachableGateway();

    /**
     * Returns a gateway whose RIS/PACS cannot be reached.
     *
     * @return the implementation under test, unreachable
     */
    protected abstract IPacsGateway unreachableGateway();

    /**
     * Returns a request id that the PACS knows (one of its studies has that accession number).
     *
     * @return a known request id
     */
    protected abstract long knownRequestId();

    /**
     * Returns the studies that the PACS has for {@link #knownRequestId()}, newest first.
     *
     * @return the expected studies
     */
    protected abstract List<PacsStudyDto> knownStudies();

    /**
     * Returns a request id that the PACS does not know (A1 of CU-24).
     *
     * @return a request with no study in the PACS
     */
    protected abstract long unknownRequestId();

    /**
     * Returns a study UID that the PACS knows.
     *
     * @return a known study UID
     */
    protected abstract String knownStudyUid();

    /**
     * Returns a study UID that the PACS does not know (E2 of CU-24).
     *
     * @return an unknown study UID
     */
    protected abstract String unknownStudyUid();

    @Test
    void findStudiesReturnsTheStudiesOfTheRequest() {
        assertThat(reachableGateway().findStudies(knownRequestId())).isEqualTo(knownStudies());
    }

    @Test
    void findStudiesReturnsAnEmptyListWhenTheRequestHasNoStudy() {
        assertThat(reachableGateway().findStudies(unknownRequestId())).isEmpty();
    }

    @Test
    void findStudiesThrowsWhenPacsCannotBeReached() {
        assertThatThrownBy(() -> unreachableGateway().findStudies(knownRequestId()))
                .isInstanceOf(PacsUnavailableException.class)
                .hasMessageContaining("cannot be reached");
    }

    @Test
    void getViewerUrlReturnsTheUrlOfAKnownStudy() {
        assertThat(reachableGateway().getViewerUrl(knownStudyUid()))
                .hasValueSatisfying(url -> assertThat(url).startsWith("http"));
    }

    @Test
    void getViewerUrlIsEmptyForAnUnknownStudy() {
        assertThat(reachableGateway().getViewerUrl(unknownStudyUid())).isEmpty();
    }

    @Test
    void getViewerUrlThrowsWhenPacsCannotBeReached() {
        assertThatThrownBy(() -> unreachableGateway().getViewerUrl(knownStudyUid()))
                .isInstanceOf(PacsUnavailableException.class)
                .hasMessageContaining("cannot be reached");
    }

    @Test
    void getStatusReportsAvailabilityAndNeverFails() {
        PacsStatusDto reachable = reachableGateway().getStatus();
        assertThat(reachable.available()).isTrue();
        assertThat(reachable.latestFailures()).isEmpty();

        PacsStatusDto unreachable = unreachableGateway().getStatus();
        assertThat(unreachable.available()).isTrue();
        assertThat(unreachable.latestFailures()).isEmpty();
    }

    @Test
    void aFailureIsVisibleInTheStatusAfterAnUnavailableCall() {
        IPacsGateway gateway = unreachableGateway();
        assertThatThrownBy(() -> gateway.findStudies(knownRequestId()))
                .isInstanceOf(PacsUnavailableException.class);

        PacsStatusDto status = gateway.getStatus();
        assertThat(status.available()).isFalse();
        assertThat(status.lastCheck()).isPresent();
        assertThat(status.latestFailures()).isNotEmpty();
        assertThat(status.latestFailures().get(0).operation()).isEqualTo("findStudies");
    }

    @Test
    void anUnknownStudyIsNotAnIntegrationFailure() {
        IPacsGateway gateway = reachableGateway();
        gateway.getViewerUrl(unknownStudyUid());

        PacsStatusDto status = gateway.getStatus();
        assertThat(status.available()).isTrue();
        assertThat(status.latestFailures()).isEmpty();
    }
}
