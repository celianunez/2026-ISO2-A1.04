package es.uclm.sescam.request.api;

import java.time.LocalDate;
import java.time.Period;

/**
 * The new recurrence of a series (A2 of CU-07). The dates still to come are recalculated from it; the requests already
 * generated do not change. Exactly one of {@code repetitions} and {@code endDate} is given.
 *
 * @param interval    time between two dates, positive; mandatory
 * @param repetitions total number of requests of the series, counting the generated ones and at least as many; or
 *                    {@code null} when {@code endDate} is given
 * @param endDate     last date a request may have, not before the first date and not in the past; or {@code null}
 *                    when {@code repetitions} is given
 */
public record FollowUpChangeDto(Period interval, Integer repetitions, LocalDate endDate) {
}
