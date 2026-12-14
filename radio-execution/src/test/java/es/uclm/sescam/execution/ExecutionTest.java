package es.uclm.sescam.execution;

import es.uclm.sescam.execution.domain.Execution;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class ExecutionTest {

    @Test
    void recordsEmptyObservationsWhenNoneAreProvided() {
        LocalDateTime start = LocalDateTime.of(2026, 12, 14, 10, 0);

        Execution execution = Execution.record(1L, 2L, start, start.plusMinutes(10),
                "Room 1", null, "physician01", Instant.parse("2026-12-14T09:10:00Z"));

        assertThat(execution.getObservations()).isEmpty();
    }
}
