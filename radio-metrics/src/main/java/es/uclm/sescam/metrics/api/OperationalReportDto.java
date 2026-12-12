package es.uclm.sescam.metrics.api;

import java.util.List;
import java.util.OptionalDouble;

/**
 * The operational report of the service (CU-16).
 *
 * @param filter           the filters it was generated with
 * @param occupancy        occupancy of each room or equipment
 * @param averageWaitDays  average waiting time from prescription to performance; empty when no test was performed
 * @param appointments     appointments of the period that match the filters
 * @param cancelled        of them, the cancelled ones
 * @param cancellationRate {@code cancelled} over {@code appointments}, from 0 to 100; empty when there are none
 */
public record OperationalReportDto(OperationalReportFilter filter, List<RoomOccupancyDto> occupancy,
                                   OptionalDouble averageWaitDays, long appointments, long cancelled,
                                   OptionalDouble cancellationRate) {

    /** Copies the list, so the record stays immutable. */
    public OperationalReportDto {
        occupancy = List.copyOf(occupancy);
    }
}
