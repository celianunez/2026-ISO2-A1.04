package es.uclm.sescam.metrics.domain;

import java.time.Instant;
import java.time.LocalDateTime;

/**
 * A performed request, as the engine reads it: the request and its first execution (D-63). It is the row shared by
 * the indicators of wait and resource use.
 *
 * @param requestId    id of the request
 * @param priority     current priority of the request (after any change of CU-15)
 * @param testTypeCode code of the test type
 * @param modality     modality of the test type, or {@code UNKNOWN} if the test type is not in the catalogue
 * @param room         room or equipment recorded in the execution
 * @param prescribedAt when the request was prescribed
 * @param performedAt  actual start of the first execution, local time of the hospital
 */
public record PerformedTest(long requestId, String priority, String testTypeCode, String modality, String room,
                            Instant prescribedAt, LocalDateTime performedAt) {
}
