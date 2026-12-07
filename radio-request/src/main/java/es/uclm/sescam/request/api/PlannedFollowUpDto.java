package es.uclm.sescam.request.api;

import java.time.LocalDate;
import java.util.Optional;

/**
 * One planned date of a follow-up series and, once its day has come, the request generated for it.
 *
 * @param date      planned date
 * @param requestId identifier of the request generated for that date; empty while it is still to come
 */
public record PlannedFollowUpDto(LocalDate date, Optional<Long> requestId) {
}
