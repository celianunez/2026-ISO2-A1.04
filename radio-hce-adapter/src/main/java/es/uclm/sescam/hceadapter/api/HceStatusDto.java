package es.uclm.sescam.hceadapter.api;

import java.util.List;

/**
 * State of the integration with HCE / admission, shown by the status page of CU-21.
 *
 * @param available      {@code true} if HCE answered the last call (or has not been called yet)
 * @param latestFailures the latest integration failures, newest first; empty if there were none
 */
public record HceStatusDto(boolean available, List<IntegrationFailureDto> latestFailures) {

    /**
     * Creates the state and makes the list of failures unmodifiable.
     *
     * @param available      {@code true} if HCE answered the last call
     * @param latestFailures the latest integration failures, newest first
     */
    public HceStatusDto {
        latestFailures = List.copyOf(latestFailures);
    }
}
