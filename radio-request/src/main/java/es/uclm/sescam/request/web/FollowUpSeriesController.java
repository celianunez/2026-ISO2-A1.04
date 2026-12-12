package es.uclm.sescam.request.web;

import es.uclm.sescam.common.api.ForbiddenOperationException;
import es.uclm.sescam.common.api.NotFoundException;
import es.uclm.sescam.request.api.FollowUpChangeDto;
import es.uclm.sescam.request.api.FollowUpSeriesDto;
import es.uclm.sescam.request.api.IRequestService;
import es.uclm.sescam.request.api.InvalidRequestException;
import es.uclm.sescam.request.api.NewFollowUpSeriesDto;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * Endpoints of CU-07: the physician orders, lists, modifies and suspends their follow-up series. The interval is an
 * ISO-8601 period ({@code "P3M"}) and the dates are {@code yyyy-MM-dd}. The timer of {@code radio-jobs} calls
 * {@code generateDueFollowUps()} directly, never over REST.
 */
@RestController
@RequestMapping("/api/requests/series")
@PreAuthorize("hasRole('PHYSICIAN')")
public class FollowUpSeriesController {

    private final IRequestService requests;

    public FollowUpSeriesController(IRequestService requests) {
        this.requests = requests;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public FollowUpSeriesDto create(@RequestBody NewFollowUpSeriesDto series) {
        return requests.createFollowUpSeries(series);
    }

    @GetMapping
    public List<FollowUpSeriesDto> mine() {
        return requests.findMySeries();
    }

    @PutMapping("/{seriesId}")
    public FollowUpSeriesDto modify(@PathVariable long seriesId, @RequestBody FollowUpChangeDto change) {
        return requests.modifySeries(seriesId, change);
    }

    @PostMapping("/{seriesId}/suspend")
    public FollowUpSeriesDto suspend(@PathVariable long seriesId) {
        return requests.suspendSeries(seriesId);
    }

    @ExceptionHandler(InvalidRequestException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> invalid(InvalidRequestException failure) {
        return Map.of("error", "bad_request", "message", failure.getMessage(), "field", failure.field());
    }

    @ExceptionHandler(NotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public Map<String, String> notFound(NotFoundException failure) {
        return Map.of("error", "not_found", "message", failure.getMessage());
    }

    @ExceptionHandler(ForbiddenOperationException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public Map<String, String> forbidden(ForbiddenOperationException failure) {
        return Map.of("error", "forbidden", "message", failure.getMessage());
    }
}
