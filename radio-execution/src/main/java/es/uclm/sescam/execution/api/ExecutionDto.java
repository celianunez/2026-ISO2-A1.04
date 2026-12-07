package es.uclm.sescam.execution.api;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

/**
 * The recorded execution of a test, as returned by {@link IExecutionService}.
 *
 * @param id              identifier of the execution
 * @param requestId       identifier of the request
 * @param appointmentId   identifier of the appointment it was recorded for
 * @param actualStart     when the test actually started
 * @param actualEnd       when it actually ended
 * @param roomOrEquipment room or equipment used
 * @param observations    observations of the physician; empty if none
 * @param physicianId     user id of the physician who recorded it
 * @param recordedAt      when it was recorded
 * @param incidents       its incidents, oldest first; empty if none
 */
public record ExecutionDto(
        long id,
        long requestId,
        long appointmentId,
        LocalDateTime actualStart,
        LocalDateTime actualEnd,
        String roomOrEquipment,
        String observations,
        String physicianId,
        Instant recordedAt,
        List<IncidentDto> incidents) {

    /**
     * Creates the execution and makes the list of incidents unmodifiable.
     *
     * @param id              identifier of the execution
     * @param requestId       identifier of the request
     * @param appointmentId   identifier of the appointment
     * @param actualStart     when the test actually started
     * @param actualEnd       when it actually ended
     * @param roomOrEquipment room or equipment used
     * @param observations    observations of the physician
     * @param physicianId     user id of the physician who recorded it
     * @param recordedAt      when it was recorded
     * @param incidents       its incidents, oldest first
     */
    public ExecutionDto {
        incidents = List.copyOf(incidents);
    }
}
