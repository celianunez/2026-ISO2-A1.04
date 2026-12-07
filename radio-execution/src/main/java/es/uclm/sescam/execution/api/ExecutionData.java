package es.uclm.sescam.execution.api;

import java.time.LocalDateTime;

/**
 * What the physician enters to record an execution (CU-10). The physician is the current user: the client never
 * sends it.
 *
 * @param actualStart     when the test actually started; mandatory, not in the future
 * @param actualEnd       when it actually ended; mandatory, after {@code actualStart}, not in the future
 * @param roomOrEquipment room or equipment used (the room of the appointment by default); mandatory
 * @param observations    observations of the physician; may be empty
 */
public record ExecutionData(LocalDateTime actualStart, LocalDateTime actualEnd, String roomOrEquipment,
        String observations) {
}
