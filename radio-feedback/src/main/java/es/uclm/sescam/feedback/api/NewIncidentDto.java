package es.uclm.sescam.feedback.api;

import java.util.Optional;

/**
 * An incident as the patient writes it (step 1 of CU-04).
 *
 * @param description   what happened; mandatory, at most {@link IFeedbackService#MAX_DESCRIPTION_LENGTH} characters
 *                      after trimming
 * @param appointmentId one of the appointments of the patient the incident is about, past or future and in any
 *                      status; empty when it is about none
 */
public record NewIncidentDto(String description, Optional<Long> appointmentId) {

    /** An absent appointment is an empty {@link Optional}, never {@code null}. */
    public NewIncidentDto {
        appointmentId = appointmentId == null ? Optional.empty() : appointmentId;
    }
}
