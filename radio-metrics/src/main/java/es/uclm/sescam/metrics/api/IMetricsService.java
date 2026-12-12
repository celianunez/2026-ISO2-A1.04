package es.uclm.sescam.metrics.api;

/**
 * Public contract of the metrics engine (iteration 6 contracts): one engine for the metrics of the physician (CU-11),
 * the operational reports (CU-16) and the global statistics (CU-22), D-11. The engine and {@link #physicianMetrics}
 * are implemented by CU-11-S (#258), {@link #operationalReport} by CU-16-S (#261) and {@link #globalStatistics} by
 * CU-22-S (#264).
 *
 * <p>The figures come from read-only queries on the tables of the other modules, the only exception of D-06 (D-63);
 * nothing is written except the audit of the access (D-10). Every operation checks its role (D-09). The days of a
 * {@link MetricsPeriod} are days of the hospital time zone.
 */
public interface IMetricsService {

    /** Longest period accepted, in days (D-63). */
    int MAX_PERIOD_DAYS = 366;

    /**
     * Returns the operational metrics of the requests prescribed by the physician of the session (CU-11): average wait
     * by priority, use of resources and follow-up compliance. Only their own requests are counted (D-47).
     *
     * @param period the period
     * @return the metrics; empty figures when there is no data (A1), never an error
     * @throws InvalidMetricsFilterException if the period is invalid
     * @throws org.springframework.security.access.AccessDeniedException if the caller does not have the physician role
     */
    PhysicianMetricsDto physicianMetrics(MetricsPeriod period);

    /**
     * Returns the operational report of the service (CU-16): occupancy by room or equipment, average wait and
     * cancellation rate.
     *
     * @param filter the period and the optional test type and priority
     * @return the report; empty figures when there is no data (A1)
     * @throws InvalidMetricsFilterException if the period is invalid or the test type or the priority is not known
     * @throws org.springframework.security.access.AccessDeniedException if the caller does not have the admissions role
     */
    OperationalReportDto operationalReport(OperationalReportFilter filter);

    /**
     * Returns the global statistics of the system (CU-22): active users, requests, appointments and performed tests,
     * by test type and by role. Counts only, no personal data (D-66). An active user is a user id with at least one
     * audit entry in the period recorded with a role, successful or failed; the {@code anonymous} entries and the
     * {@code system} timer are excluded.
     *
     * @param period the period
     * @return the statistics; zero counts when there is no data (A1)
     * @throws InvalidMetricsFilterException if the period is invalid
     * @throws org.springframework.security.access.AccessDeniedException if the caller does not have the administrator
     *                                                                   role
     */
    GlobalStatisticsDto globalStatistics(MetricsPeriod period);

    /**
     * Exports the operational report (step 4 of CU-16), with the same figures as {@link #operationalReport}.
     *
     * @param filter the period and the optional test type and priority
     * @param format the format of the file
     * @return the file
     * @throws InvalidMetricsFilterException if the period is invalid or the test type or the priority is not known
     * @throws org.springframework.security.access.AccessDeniedException if the caller does not have the admissions role
     */
    ExportedFile exportOperationalReport(OperationalReportFilter filter, ExportFormat format);

    /**
     * Exports the global statistics (step 4 of CU-22), with the same figures as {@link #globalStatistics}.
     *
     * @param period the period
     * @param format the format of the file
     * @return the file
     * @throws InvalidMetricsFilterException if the period is invalid
     * @throws org.springframework.security.access.AccessDeniedException if the caller does not have the administrator
     *                                                                   role
     */
    ExportedFile exportGlobalStatistics(MetricsPeriod period, ExportFormat format);
}
