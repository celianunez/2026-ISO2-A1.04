package es.uclm.sescam.pacsadapter.infrastructure;

import es.uclm.sescam.pacsadapter.api.IPacsGateway;
import es.uclm.sescam.pacsadapter.api.PacsStatusDto;
import es.uclm.sescam.pacsadapter.api.PacsStudyDto;
import es.uclm.sescam.pacsadapter.api.PacsUnavailableException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests of the PACS simulator (CU-24-S).
 */
class SimulatedPacsGatewayTest {

    @Test
    void returnsFictitiousStudiesOfARequestNewestFirst() {
        IPacsGateway gateway = new SimulatedPacsGateway("up", false);

        assertThat(gateway.findStudies(1L)).containsExactly(
                new PacsStudyDto("2.25.1001", "CR", LocalDate.of(2026, 11, 30), "Chest PA"),
                new PacsStudyDto("2.25.1002", "US", LocalDate.of(2026, 11, 28),
                        "Abdominal ultrasound"));
        assertThat(gateway.findStudies(2L)).containsExactly(
                new PacsStudyDto("2.25.2001", "MR", LocalDate.of(2026, 12, 1),
                        "Brain without contrast"));
    }

    @Test
    void returnsEmptyListWhenTheRequestHasNoStudy() {
        IPacsGateway gateway = new SimulatedPacsGateway("up", false);

        assertThat(gateway.findStudies(999L)).isEmpty();
    }

    @Test
    void returnsViewerUrlForKnownStudyAndEmptyForUnknownOrBlank() {
        IPacsGateway gateway = new SimulatedPacsGateway("up", false);

        assertThat(gateway.getViewerUrl("2.25.1001"))
                .contains("https://pacs.example.org/viewer?StudyInstanceUID=2.25.1001");
        assertThat(gateway.getViewerUrl("2.25.9999")).isEmpty();
        assertThat(gateway.getViewerUrl(null)).isEmpty();
        assertThat(gateway.getViewerUrl("")).isEmpty();
        assertThat(gateway.getViewerUrl("   ")).isEmpty();
    }

    @Test
    void blankStudyUidDoesNotChangeStatus() {
        IPacsGateway gateway = new SimulatedPacsGateway("unavailable", false);

        assertThat(gateway.getViewerUrl("   ")).isEmpty();

        PacsStatusDto status = gateway.getStatus();
        assertThat(status.available()).isTrue();
        assertThat(status.latestFailures()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
            "unavailable, The RIS/PACS cannot be reached",
            "timeout, The RIS/PACS did not answer in time",
            "error, The RIS/PACS returned an invalid answer"
    })
    void throwsAndRecordsFailureForEachConfiguredMode(String mode, String message) {
        IPacsGateway gateway = new SimulatedPacsGateway(mode, false);

        assertThatThrownBy(() -> gateway.findStudies(1L))
                .isInstanceOf(PacsUnavailableException.class)
                .hasMessage(message);
        assertThatThrownBy(() -> gateway.getViewerUrl("2.25.1001"))
                .isInstanceOf(PacsUnavailableException.class)
                .hasMessage(message);

        PacsStatusDto status = gateway.getStatus();
        assertThat(status.available()).isFalse();
        assertThat(status.lastCheck()).isPresent();
        assertThat(status.latestFailures()).hasSize(2);
        assertThat(status.latestFailures().get(0).operation()).isEqualTo("getViewerUrl");
        assertThat(status.latestFailures().get(1).operation()).isEqualTo("findStudies");
        assertThat(status.latestFailures().get(0).message()).isEqualTo(message);
    }

    @Test
    void getStatusStartsAvailableWithNoFailuresAndNoCheck() {
        IPacsGateway gateway = new SimulatedPacsGateway("up", false);
        PacsStatusDto status = gateway.getStatus();

        assertThat(status.available()).isTrue();
        assertThat(status.lastCheck()).isEmpty();
        assertThat(status.latestFailures()).isEmpty();
    }

    @Test
    void statusRecordsTheLastCheckAfterASuccessfulCall() {
        IPacsGateway gateway = new SimulatedPacsGateway("up", false);
        gateway.findStudies(1L);

        PacsStatusDto status = gateway.getStatus();
        assertThat(status.available()).isTrue();
        assertThat(status.lastCheck()).isPresent();
        assertThat(status.latestFailures()).isEmpty();
    }

    @Test
    void keepsOnlyTheLastTwentyFailures() {
        IPacsGateway gateway = new SimulatedPacsGateway("unavailable", false);

        for (int i = 0; i < SimulatedPacsGateway.MAX_FAILURES + 5; i++) {
            assertThatThrownBy(() -> gateway.findStudies(1L))
                    .isInstanceOf(PacsUnavailableException.class);
        }

        PacsStatusDto status = gateway.getStatus();
        assertThat(status.available()).isFalse();
        assertThat(status.latestFailures()).hasSize(SimulatedPacsGateway.MAX_FAILURES);
        assertThat(status.latestFailures().get(0).operation()).isEqualTo("findStudies");
    }

    @Test
    void rejectsAnUnsupportedModeAtStartup() {
        assertThatThrownBy(() -> new SimulatedPacsGateway("timout", false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("timout");
    }
}

