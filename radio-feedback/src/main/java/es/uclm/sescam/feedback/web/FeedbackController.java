package es.uclm.sescam.feedback.web;

import es.uclm.sescam.feedback.api.IFeedbackService;
import es.uclm.sescam.feedback.api.IncidentDto;
import es.uclm.sescam.feedback.api.InvalidFeedbackException;
import es.uclm.sescam.feedback.api.NewIncidentDto;
import es.uclm.sescam.feedback.api.SurveyAlreadyAnsweredException;
import es.uclm.sescam.feedback.api.SurveyAnswersDto;
import es.uclm.sescam.feedback.api.SurveyDto;
import es.uclm.sescam.request.api.RequestDto;
import es.uclm.sescam.scheduling.api.AppointmentDto;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * REST access of the patient to their incidents and their satisfaction surveys (CU-04).
 *
 * <p>Only the patient role reaches these endpoints ({@code @PreAuthorize}, E3, D-09); the service checks the role
 * again. The two handlers of the controller answer the errors of CU-04 that the global handler of {@code radio-app}
 * does not know: the invalid input names the field ({@code 400}) and the survey that is already answered is a
 * conflict ({@code 409}).
 */
@RestController
@RequestMapping("/api/feedback")
@PreAuthorize("hasRole('PATIENT')")
public class FeedbackController {

    private final IFeedbackService feedback;

    /**
     * Creates the controller.
     *
     * @param feedback the incidents and surveys of the patient of the session
     */
    public FeedbackController(IFeedbackService feedback) {
        this.feedback = feedback;
    }

    /**
     * The incidents of the patient of the session, newest first.
     *
     * @return the incidents, or an empty list when the patient has none (A2)
     */
    @GetMapping("/incidents")
    public List<IncidentDto> incidents() {
        return feedback.getMyIncidents();
    }

    /**
     * Stores an incident of the patient of the session.
     *
     * @param incident the description and, optionally, the appointment it is about
     * @return the stored incident, open
     */
    @PostMapping("/incidents")
    @ResponseStatus(HttpStatus.CREATED)
    public IncidentDto submitIncident(@RequestBody(required = false) NewIncidentDto incident) {
        return feedback.submitIncident(incident);
    }

    /**
     * The completed tests of the patient of the session whose survey is not answered yet.
     *
     * @return the tests that can still be rated, or an empty list
     */
    @GetMapping("/tests-awaiting-survey")
    public List<RequestDto> testsAwaitingSurvey() {
        return feedback.getTestsAwaitingSurvey();
    }

    /**
     * Every appointment of the patient of the session, in any status (past, future and cancelled), newest first: the
     * appointments an incident can be about (D-64, D-69).
     *
     * @return the appointments of the patient, or an empty list
     */
    @GetMapping("/appointments")
    public List<AppointmentDto> appointments() {
        return feedback.getMyAppointments();
    }

    /**
     * Stores the answers of the survey of a completed test of the patient of the session.
     *
     * @param requestId identifier of the completed test
     * @param answers   the three ratings and the optional comment
     * @return the stored survey
     */
    @PostMapping("/surveys/{requestId}")
    @ResponseStatus(HttpStatus.CREATED)
    public SurveyDto submitSurvey(@PathVariable("requestId") long requestId,
            @RequestBody(required = false) SurveyAnswersDto answers) {
        return feedback.submitSurvey(requestId, answers);
    }

    /**
     * @param failure the invalid input
     * @return HTTP 400 with the name of the field that is wrong
     */
    @ExceptionHandler(InvalidFeedbackException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> invalid(InvalidFeedbackException failure) {
        return Map.of("error", "bad_request", "field", failure.field(), "message", failure.getMessage());
    }

    /**
     * @param failure the survey that is already answered
     * @return HTTP 409, because there is one survey per completed test
     */
    @ExceptionHandler(SurveyAlreadyAnsweredException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public Map<String, String> alreadyAnswered(SurveyAlreadyAnsweredException failure) {
        return Map.of("error", "survey_already_answered", "message", failure.getMessage());
    }
}
