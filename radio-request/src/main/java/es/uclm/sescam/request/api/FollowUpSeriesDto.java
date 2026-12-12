package es.uclm.sescam.request.api;

import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.util.List;
import java.util.Optional;

/**
 * A follow-up series of CU-07, as returned by {@link IRequestService}.
 *
 * @param id                 identifier of the series
 * @param patientId          identifier of the patient
 * @param testTypeCode       code of the test type
 * @param clinicalIndication clinical reason, copied to every generated request
 * @param justification      justification, copied to every generated request
 * @param priority           code of the priority level of its requests
 * @param interval           time between two dates
 * @param firstDate          date of the first request
 * @param repetitions        number of requests of the series; empty when it ends at {@code endDate}
 * @param endDate            last date a request may have; empty when it ends after {@code repetitions}
 * @param status             state of the series
 * @param physicianId        user id of the physician who ordered it, who owns it (D-47)
 * @param createdAt          when it was ordered
 * @param plannedDates       every planned date, oldest first, with the request already generated for it
 */
public record FollowUpSeriesDto(
        long id,
        String patientId,
        String testTypeCode,
        String clinicalIndication,
        String justification,
        String priority,
        Period interval,
        LocalDate firstDate,
        Optional<Integer> repetitions,
        Optional<LocalDate> endDate,
        SeriesStatus status,
        String physicianId,
        Instant createdAt,
        List<PlannedFollowUpDto> plannedDates) {

    /**
     * Creates the series and makes the list of planned dates unmodifiable.
     *
     * @param id                 identifier of the series
     * @param patientId          identifier of the patient
     * @param testTypeCode       code of the test type
     * @param clinicalIndication clinical reason
     * @param justification      justification
     * @param priority           code of the priority level
     * @param interval           time between two dates
     * @param firstDate          date of the first request
     * @param repetitions        number of requests of the series
     * @param endDate            last date a request may have
     * @param status             state of the series
     * @param physicianId        user id of the physician who ordered it
     * @param createdAt          when it was ordered
     * @param plannedDates       every planned date, oldest first
     */
    public FollowUpSeriesDto {
        plannedDates = List.copyOf(plannedDates);
    }
}
