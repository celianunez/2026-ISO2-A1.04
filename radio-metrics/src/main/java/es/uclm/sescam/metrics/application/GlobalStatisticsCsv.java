package es.uclm.sescam.metrics.application;

import es.uclm.sescam.metrics.api.CountByRoleDto;
import es.uclm.sescam.metrics.api.CountByTestTypeDto;
import es.uclm.sescam.metrics.api.ExportFormat;
import es.uclm.sescam.metrics.api.ExportedFile;
import es.uclm.sescam.metrics.api.GlobalStatisticsDto;

import java.nio.charset.StandardCharsets;

/**
 * The CSV file of the global statistics (step 4 of CU-22, D-63): UTF-8, one header row, the same figures as the
 * screen and no personal data, only counts. The rows are in long format, one figure per row, so the file opens in a
 * spreadsheet and a new breakdown can be added without changing the header:
 *
 * <pre>
 * Kind,Metric,Scope,Value
 * Total,Active users,,7
 * TestType,Requests,RX-THORAX,5
 * Role,Active users,PHYSICIAN,3
 * </pre>
 */
final class GlobalStatisticsCsv {

    static final String CONTENT_TYPE = "text/csv;charset=UTF-8";

    private static final String HEADER = "Kind,Metric,Scope,Value";

    private GlobalStatisticsCsv() {
    }

    /**
     * Builds the file.
     *
     * @param statistics the statistics, as the screen shows them
     * @param format     the format asked for; only {@link ExportFormat#CSV} is agreed
     * @return the file, ready to be downloaded
     * @throws IllegalArgumentException if the format is not supported
     */
    static ExportedFile export(GlobalStatisticsDto statistics, ExportFormat format) {
        if (format != ExportFormat.CSV) {
            throw new IllegalArgumentException("Unsupported export format: " + format);
        }
        StringBuilder csv = new StringBuilder(HEADER).append('\n');
        row(csv, "Total", "Active users", "", statistics.activeUsers());
        row(csv, "Total", "Requests", "", statistics.requests());
        row(csv, "Total", "Appointments", "", statistics.appointments());
        row(csv, "Total", "Performed tests", "", statistics.performedTests());
        for (CountByTestTypeDto type : statistics.byTestType()) {
            row(csv, "TestType", "Requests", type.testTypeCode(), type.requests());
            row(csv, "TestType", "Appointments", type.testTypeCode(), type.appointments());
            row(csv, "TestType", "Performed tests", type.testTypeCode(), type.performedTests());
        }
        for (CountByRoleDto role : statistics.byRole()) {
            row(csv, "Role", "Active users", role.role().name(), role.activeUsers());
        }
        String fileName = "global-statistics-" + statistics.period().from() + "-" + statistics.period().to() + ".csv";
        return new ExportedFile(fileName, CONTENT_TYPE, csv.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static void row(StringBuilder csv, String kind, String metric, String scope, long value) {
        csv.append(kind).append(',').append(metric).append(',').append(scope).append(',').append(value).append('\n');
    }
}
