package es.uclm.sescam.request.web;

import es.uclm.sescam.request.api.FollowUpCalendarEntryDto;
import es.uclm.sescam.request.api.IRequestService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Patient-only endpoint for CU-05: the follow-up calendar of the patient of the session.
 *
 * <p>The patient is taken from the session (D-44), never as a parameter, so another patient's calendar cannot be
 * asked for. Only the patient role may call it (D-09); every series returned is audited (D-10). The answer is the
 * {@link FollowUpCalendarEntryDto} of the iteration 6 contracts (D-65): the test type and the planned dates of each
 * active series, without the clinical data written for the staff.
 */
@RestController
@RequestMapping("/api/requests/follow-up/calendar")
@PreAuthorize("hasRole('PATIENT')")
public class FollowUpCalendarController {

    private final IRequestService requests;

    /**
     * Creates the controller.
     *
     * @param requests the request service
     */
    public FollowUpCalendarController(IRequestService requests) {
        this.requests = requests;
    }

    /**
     * Returns the follow-up calendar of the patient of the session.
     *
     * @return the active series with their planned dates, or an empty list if there are none
     */
    @GetMapping
    public List<FollowUpCalendarEntryDto> calendar() {
        return requests.getFollowUpCalendar();
    }
}
