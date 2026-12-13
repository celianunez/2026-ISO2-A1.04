package es.uclm.sescam.metrics.application;

import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.common.api.CurrentUser;
import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.common.api.UserRef;
import es.uclm.sescam.metrics.api.ExportFormat;
import es.uclm.sescam.metrics.api.ExportedFile;
import es.uclm.sescam.metrics.api.GlobalStatisticsDto;
import es.uclm.sescam.metrics.api.IMetricsService;
import es.uclm.sescam.metrics.api.InvalidMetricsFilterException;
import es.uclm.sescam.metrics.domain.OperationalReportCalculator;
import es.uclm.sescam.metrics.api.MetricsPeriod;
import es.uclm.sescam.metrics.api.OperationalReportDto;
import es.uclm.sescam.metrics.api.OperationalReportFilter;
import es.uclm.sescam.metrics.api.PhysicianMetricsDto;
import es.uclm.sescam.metrics.domain.GlobalStatisticsCalculator;
import es.uclm.sescam.metrics.domain.PeriodBounds;
import es.uclm.sescam.metrics.domain.PhysicianMetricsCalculator;
import es.uclm.sescam.metrics.infrastructure.MetricsQueries;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Optional;

/**
 * The metrics engine (D-11, D-63): one service for CU-11, CU-16 and CU-22. Every figure comes from the read-only
 * queries of {@link MetricsQueries}; the only row written is the audit of the access (D-10).
 *
 * <p>CU-11-S (#258) implements {@link #physicianMetrics}, and CU-22-S (#264) {@link #globalStatistics} with its
 * export. CU-16-S (#261) reports on operations for admissions.
 */
@Service
@Transactional(readOnly = true)
public class MetricsService implements IMetricsService {

    /** Action of the audit entry of a consultation of metrics. */
    static final String READ = "READ";

    private final MetricsQueries queries;
    private final IAuditService audit;
    private final Clock clock;

    public MetricsService(MetricsQueries queries, IAuditService audit, ObjectProvider<Clock> clocks) {
        this.queries = queries;
        this.audit = audit;
        this.clock = clocks.getIfUnique(() -> Clock.system(PeriodBounds.HOSPITAL_ZONE));
    }

    @Override
    @PreAuthorize("hasRole('PHYSICIAN')")
    public PhysicianMetricsDto physicianMetrics(MetricsPeriod period) {
        PeriodBounds bounds = PeriodBounds.of(period);
        String physicianId = CurrentUser.requireUserId();
        LocalDate today = today();
        PhysicianMetricsDto metrics = PhysicianMetricsCalculator.compute(bounds, queries.priorityLevels(today),
                queries.performedTests(bounds, Optional.of(physicianId)),
                queries.followUpDates(bounds, physicianId), today);
        audit.record(new UserRef(physicianId, physicianId, Role.PHYSICIAN), READ, resource("physician", bounds));
        return metrics;
    }

    @Override
    @PreAuthorize("hasRole('ADMISSIONS')")
    public OperationalReportDto operationalReport(OperationalReportFilter filter) {
        var report = computeOperational(filter);
        auditOperational(filter, "operational");
        return report;
    }

    @Override
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public GlobalStatisticsDto globalStatistics(MetricsPeriod period) {
        PeriodBounds bounds = PeriodBounds.of(period);
        GlobalStatisticsDto statistics = computeGlobal(bounds);
        auditGlobal(bounds, "global");
        return statistics;
    }

    @Override
    @PreAuthorize("hasRole('ADMISSIONS')")
    public ExportedFile exportOperationalReport(OperationalReportFilter filter, ExportFormat format) {
        if (format != ExportFormat.CSV) {
            throw new IllegalArgumentException("Unsupported export format");
        }
        var file = OperationalReportCsv.write(computeOperational(filter));
        auditOperational(filter, "operational/export");
        return file;
    }

    private OperationalReportDto computeOperational(OperationalReportFilter filter) {
        PeriodBounds bounds = PeriodBounds.of(filter.period());
        filter.testTypeCode().ifPresent(code -> {
            if (!queries.knownTestType(code)) {
                throw new InvalidMetricsFilterException("testTypeCode", "Unknown test type");
            }
        });
        filter.priority().ifPresent(code -> {
            if (queries.priorityLevels(today()).stream().noneMatch(level -> code.equals(level.code()))) {
                throw new InvalidMetricsFilterException("priority", "Unknown priority");
            }
        });
        return OperationalReportCalculator.calculate(filter, queries.slots(bounds, filter),
                queries.schedules(bounds), queries.performedTests(bounds, Optional.empty()));
    }

    private void auditOperational(OperationalReportFilter filter, String path) {
        String id = CurrentUser.requireUserId();
        audit.record(new UserRef(id, id, Role.ADMISSIONS), READ, resource(path, PeriodBounds.of(filter.period())));
    }

    @Override
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public ExportedFile exportGlobalStatistics(MetricsPeriod period, ExportFormat format) {
        PeriodBounds bounds = PeriodBounds.of(period);
        GlobalStatisticsDto statistics = computeGlobal(bounds);
        // The audit of a download is told apart from the audit of a consultation by the resource (D-10).
        auditGlobal(bounds, "global/export");
        return GlobalStatisticsCsv.export(statistics, format);
    }

    /** The figures of CU-22, without the audit: the consultation and the export write their own entry. */
    private GlobalStatisticsDto computeGlobal(PeriodBounds bounds) {
        return GlobalStatisticsCalculator.compute(bounds.period(),
                queries.activeUsers(bounds), queries.requestsByTestType(bounds),
                queries.appointmentsByTestType(bounds), queries.performedTestsByTestType(bounds),
                queries.activeUsersByRole(bounds));
    }

    private void auditGlobal(PeriodBounds bounds, String indicator) {
        String administratorId = CurrentUser.requireUserId();
        audit.record(new UserRef(administratorId, administratorId, Role.ADMINISTRATOR), READ,
                resource(indicator, bounds));
    }

    /** Today in the hospital, for the priority levels in force and the follow-up tolerance. */
    private LocalDate today() {
        return LocalDate.now(clock.withZone(PeriodBounds.HOSPITAL_ZONE));
    }

    /** The resource of the audit: the indicator and the period; the user is already in the entry. */
    static String resource(String indicator, PeriodBounds bounds) {
        return "metrics/" + indicator + "/" + bounds.from() + "/" + bounds.to();
    }
}
