package es.uclm.sescam.metrics.domain;

import java.time.LocalDate;
import java.time.Period;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * An active follow-up series of CU-07, as the metrics read it: enough of its recurrence to know the planned dates whose
 * request has not been created yet. A date that the timer has not generated (D-60: an inactive patient, or a run that
 * failed and is retried) is still a planned date of the physician, so it must count in the follow-up compliance.
 *
 * <p>The rule is the one of {@code FollowUpSeries} in {@code radio-request}: date {@code n}, counted from 0, is
 * {@code anchorDate + interval × (n − anchorIndex)}; the series has a date at position {@code n} while {@code n} is
 * below its repetitions, or while that date is not after its end date; and it never has more than {@link #MAX_DATES}
 * dates. The positions below {@code generated} already have their request, and are read from the occurrences.
 *
 * @param anchorDate  date of the anchor position
 * @param anchorIndex position of the anchor
 * @param interval    positive interval between two dates
 * @param generated   number of dates whose request has been created
 * @param repetitions number of dates, if the series has one
 * @param endDate     last possible date, if the series has one
 */
public record ActiveSeries(LocalDate anchorDate, int anchorIndex, Period interval, int generated,
        Optional<Integer> repetitions, Optional<LocalDate> endDate) {

    /** Most dates a series may have, as in {@code FollowUpSeries.MAX_DATES}. */
    public static final int MAX_DATES = 52;

    /**
     * The planned dates of the series whose request has not been created yet and that fall in a period.
     *
     * @param from first day of the period
     * @param to   last day of the period, included
     * @return the dates, in order
     */
    public List<LocalDate> datesNotGenerated(LocalDate from, LocalDate to) {
        List<LocalDate> dates = new ArrayList<>();
        for (int index = generated; index < MAX_DATES && hasDate(index); index++) {
            LocalDate date = dateAt(index);
            if (date.isAfter(to)) {
                break;
            }
            if (!date.isBefore(from)) {
                dates.add(date);
            }
        }
        return dates;
    }

    private LocalDate dateAt(int index) {
        return anchorDate.plus(interval.multipliedBy(index - anchorIndex));
    }

    private boolean hasDate(int index) {
        if (repetitions.isPresent()) {
            return index < repetitions.get();
        }
        return endDate.filter(end -> !dateAt(index).isAfter(end)).isPresent();
    }
}
