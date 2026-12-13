package es.uclm.sescam.feedback.api;

import es.uclm.sescam.request.api.RequestDto;
import es.uclm.sescam.scheduling.api.AppointmentDto;

import java.util.List;
import java.util.Optional;

/**
 * Public contract of the incidents and the satisfaction surveys of the patients (CU-04, iteration 6 contracts, D-64).
 * Implemented by CU-04-S (#252).
 *
 * <p>This is the interface merged in #249, extended with {@code getMyAppointments()} (D-69, asked in the review of
 * #250); the operations of #249 keep their signatures and their behaviour.
 *
 * <p>Every operation is for the patient of the session (health card number, D-44), never for a patient given as a
 * parameter, and is allowed only to the patient role (D-09). Every incident and survey written or read is audited
 * (D-10). The completed tests come from {@code IRequestService.findMyRequestsAsPatient()} (D-59). The ownership of the
 * appointment of an incident is checked with the unaudited lookup
 * {@code ISchedulingService.findAppointmentOwnership(...)} (D-69), and the appointment is read with
 * {@code ISchedulingService.findAppointmentById(...)} (D-49) only once the access is allowed, so it may be any
 * appointment of the patient, past or future and in any status (D-64).
 */
public interface IFeedbackService {

    /** Maximum length of the description of an incident, after trimming. */
    int MAX_DESCRIPTION_LENGTH = 1000;

    /** Maximum length of the comment of a survey, after trimming. */
    int MAX_COMMENT_LENGTH = 1000;

    /** Lowest rating of a question of the survey. */
    int MIN_RATING = 1;

    /** Highest rating of a question of the survey. */
    int MAX_RATING = 5;

    /**
     * Stores an incident of the patient of the session (steps 1–2 of CU-04), {@link IncidentStatus#OPEN}, and audits
     * it.
     *
     * @param incident the description and, optionally, one of the appointments of the patient, in any status
     * @return the stored incident
     * @throws InvalidFeedbackException if the description is blank or too long (field {@code description}), or the
     *                                  appointment does not exist or is of another patient (field
     *                                  {@code appointmentId}; the same answer for both, so the existence of another
     *                                  patient's appointment is not revealed, E1)
     * @throws org.springframework.security.access.AccessDeniedException if the caller does not have the patient role
     */
    IncidentDto submitIncident(NewIncidentDto incident);

    /**
     * Returns the incidents of the patient of the session, newest first (step 3 of CU-04).
     *
     * @return the incidents, or an empty list if there are none (A2)
     * @throws org.springframework.security.access.AccessDeniedException if the caller does not have the patient role
     */
    List<IncidentDto> getMyIncidents();

    /**
     * Returns the completed tests of the patient of the session whose survey is not answered yet (A1 of CU-04): their
     * requests in {@code PERFORMED} or {@code REPORTED}, newest first.
     *
     * @return the requests that can still be rated, or an empty list
     * @throws org.springframework.security.access.AccessDeniedException if the caller does not have the patient role
     */
    List<RequestDto> getTestsAwaitingSurvey();

    /**
     * Returns every appointment of the patient of the session, in any status: the past ones, the future ones and the
     * cancelled ones, newest first (D-69). The patient chooses the appointment an incident is about from this list,
     * so it must offer the same appointments the server accepts (D-64); the agenda of {@code GET
     * /api/appointments/mine} only has the future ones that are not cancelled.
     *
     * <p>Every appointment returned is audited as a {@code READ} of the patient's own data (D-10), by the module that
     * owns the appointments.
     *
     * @return the appointments of the patient, or an empty list if they have none
     * @throws org.springframework.security.access.AccessDeniedException if the caller does not have the patient role
     */
    List<AppointmentDto> getMyAppointments();

    /**
     * Stores the answers of the survey of a completed test of the patient of the session (A1 of CU-04) and audits
     * them. There is one survey per completed test.
     *
     * @param requestId identifier of a request of the patient in {@code PERFORMED} or {@code REPORTED}
     * @param answers   the three ratings and the optional comment
     * @return the stored survey
     * @throws InvalidFeedbackException if a rating is out of range, the comment is too long, or the request of the
     *                                  patient is not completed (field {@code requestId})
     * @throws es.uclm.sescam.common.api.NotFoundException if the request does not exist (404)
     * @throws es.uclm.sescam.common.api.ForbiddenOperationException if the request is of another patient (403); the
     *                                                                denied access is audited as a failure, as in
     *                                                                CU-03 (D-56)
     * @throws SurveyAlreadyAnsweredException if the survey of that request is already answered
     * @throws org.springframework.security.access.AccessDeniedException if the caller does not have the patient role
     */
    SurveyDto submitSurvey(long requestId, SurveyAnswersDto answers);
}
