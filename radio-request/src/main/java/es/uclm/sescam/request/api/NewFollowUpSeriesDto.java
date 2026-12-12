package es.uclm.sescam.request.api;

import java.time.LocalDate;
import java.time.Period;

/**
 * What a physician orders in CU-07: a test repeated at an interval. The physician is the current user: the client
 * never sends it. Exactly one of {@code repetitions} and {@code endDate} is given.
 *
 * @param patientId          identifier of an active patient (CU-12); mandatory
 * @param testTypeCode       code of a requestable test type suitable for follow-up
 *                           ({@code TestTypeDto.suitableForFollowUp}, CU-23); mandatory
 * @param clinicalIndication clinical reason of the follow-up, copied to every generated request; mandatory
 * @param justification      justification, copied to every generated request; mandatory
 * @param priority           code of a priority level configured in CU-17; mandatory
 * @param interval           time between two dates, positive, for example {@code P3M} (every 3 months); mandatory
 * @param firstDate          date of the first request; mandatory, not in the past
 * @param repetitions        number of requests of the series, at least 1; {@code null} when {@code endDate} is given
 * @param endDate            last date a request may have, not before {@code firstDate}; {@code null} when
 *                           {@code repetitions} is given
 */
public record NewFollowUpSeriesDto(
        String patientId,
        String testTypeCode,
        String clinicalIndication,
        String justification,
        String priority,
        Period interval,
        LocalDate firstDate,
        Integer repetitions,
        LocalDate endDate) {
}
