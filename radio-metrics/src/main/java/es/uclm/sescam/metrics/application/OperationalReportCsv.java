package es.uclm.sescam.metrics.application;

import es.uclm.sescam.metrics.api.ExportedFile;
import es.uclm.sescam.metrics.api.OperationalReportDto;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.OptionalDouble;

/** Long format shared with CU-22. No identifying data. */
final class OperationalReportCsv {
    private OperationalReportCsv() {}

    static ExportedFile write(OperationalReportDto report) {
        var csv = new StringBuilder("Kind,Metric,Scope,Value\n");
        for (var room : report.occupancy()) {
            String scope = cell(room.roomCode());
            csv.append("Room,BookedMinutes,").append(scope).append(',').append(room.bookedMinutes()).append('\n');
            csv.append("Room,OpenMinutes,").append(scope).append(',').append(room.openMinutes()).append('\n');
            csv.append("Room,OccupancyPercentage,").append(scope).append(',')
                    .append(number(room.occupancyPercentage())).append('\n');
        }
        csv.append("Report,AverageWaitDays,,").append(number(report.averageWaitDays())).append('\n');
        csv.append("Report,Appointments,,").append(report.appointments()).append('\n');
        csv.append("Report,Cancelled,,").append(report.cancelled()).append('\n');
        csv.append("Report,CancellationRate,,").append(number(report.cancellationRate())).append('\n');
        var period = report.filter().period();
        return new ExportedFile("operational-report-" + period.from() + "-" + period.to() + ".csv",
                "text/csv;charset=UTF-8", csv.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static String number(OptionalDouble value) {
        return value.isPresent() ? String.format(Locale.ROOT, "%.2f", value.getAsDouble()) : "";
    }

    private static String cell(String code) {
        String safe = code.stripLeading().matches("(?s)[=+@-].*") ? "'" + code : code;
        return "\"" + safe.replace("\"", "\"\"") + "\"";
    }
}
