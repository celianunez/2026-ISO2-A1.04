package es.uclm.sescam.request.api;

import java.util.List;

/**
 * One follow-up series as the patient sees it in their calendar (CU-05): what test is planned and when. Unlike
 * {@link FollowUpSeriesDto} it has no clinical indication, justification or physician, which are written for the
 * staff (D-65).
 *
 * @param seriesId     identifier of the series
 * @param testTypeCode code of the test type of the series
 * @param status       state of the series; the calendar lists only {@link SeriesStatus#ACTIVE} series
 * @param plannedDates every planned date, oldest first, with the request already generated for it
 */
public record FollowUpCalendarEntryDto(long seriesId, String testTypeCode, SeriesStatus status,
                                       List<PlannedFollowUpDto> plannedDates) {

    /** Copies the list, so the record stays immutable. */
    public FollowUpCalendarEntryDto {
        plannedDates = List.copyOf(plannedDates);
    }
}
