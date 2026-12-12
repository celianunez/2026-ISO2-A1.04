package es.uclm.sescam.report.api;

import java.time.LocalDate;

/**
 * Filters of the test history of the patient (step 2 of CU-03). A {@code null} or blank field means "no filter on
 * that field"; the filters only narrow the tests of the patient of the session.
 *
 * @param from         only the tests performed on or after this day
 * @param to           only the tests performed on or before this day; not before {@code from}
 * @param testTypeCode only the tests of this test type
 */
public record HistoryFilter(LocalDate from, LocalDate to, String testTypeCode) {

    /**
     * Returns a filter that matches every test of the patient.
     *
     * @return a filter without conditions
     */
    public static HistoryFilter all() {
        return new HistoryFilter(null, null, null);
    }
}
