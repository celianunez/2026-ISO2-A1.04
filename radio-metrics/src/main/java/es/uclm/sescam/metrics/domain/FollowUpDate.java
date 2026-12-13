package es.uclm.sescam.metrics.domain;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;

/**
 * A planned date of a follow-up series (CU-07) and when its request was performed, if it was.
 *
 * @param plannedDate the planned date
 * @param performedAt actual start of the first execution of its request, local time of the hospital; empty if the
 *                    request has not been performed
 */
public record FollowUpDate(LocalDate plannedDate, Optional<LocalDateTime> performedAt) {
}
