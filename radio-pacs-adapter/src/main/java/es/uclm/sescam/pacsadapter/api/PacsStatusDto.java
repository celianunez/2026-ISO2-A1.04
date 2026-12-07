package es.uclm.sescam.pacsadapter.api;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * State of the integration with the RIS/PACS, shown by the status page of CU-24 (administrator only). Reading it is
 * not clinical data.
 *
 * @param available      {@code true} if the PACS answered the last call (or has not been called yet)
 * @param lastCheck      when the PACS was last called; empty if it has not been called yet
 * @param latestFailures the latest integration failures, newest first; empty if there were none
 */
public record PacsStatusDto(boolean available, Optional<Instant> lastCheck, List<PacsFailureDto> latestFailures) {

    /**
     * Creates the state and makes the list of failures unmodifiable.
     *
     * @param available      {@code true} if the PACS answered the last call
     * @param lastCheck      when the PACS was last called
     * @param latestFailures the latest integration failures, newest first
     */
    public PacsStatusDto {
        latestFailures = List.copyOf(latestFailures);
    }
}
