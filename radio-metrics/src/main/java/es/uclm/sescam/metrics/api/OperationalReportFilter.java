package es.uclm.sescam.metrics.api;

import java.util.Optional;

/**
 * The filters of an operational report (step 1 of CU-16).
 *
 * @param period       the period of the report
 * @param testTypeCode only the requests of this test type; empty for every test type
 * @param priority     only the requests of this configured priority level (CU-17); empty for every priority
 */
public record OperationalReportFilter(MetricsPeriod period, Optional<String> testTypeCode, Optional<String> priority) {

    /** An absent filter is an empty {@link Optional}, never {@code null}. */
    public OperationalReportFilter {
        testTypeCode = testTypeCode == null ? Optional.empty() : testTypeCode;
        priority = priority == null ? Optional.empty() : priority;
    }
}
