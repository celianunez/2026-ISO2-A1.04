package es.uclm.sescam.request.web;

import es.uclm.sescam.request.api.IRequestService;
import es.uclm.sescam.request.api.InvalidRequestException;
import es.uclm.sescam.request.api.NewRequestDto;
import es.uclm.sescam.request.api.RequestDto;
import es.uclm.sescam.request.api.RequestFilter;
import es.uclm.sescam.request.api.RequestStatus;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** Endpoints of CU-06: physicians prescribe and list their requests; admissions reads the pending list. */
@RestController
@RequestMapping("/api/requests")
public class RequestController {

    private final IRequestService requests;

    public RequestController(IRequestService requests) {
        this.requests = requests;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('PHYSICIAN')")
    public RequestDto create(@RequestBody NewRequestDto request) {
        return requests.create(request);
    }

    @GetMapping
    @PreAuthorize("hasRole('PHYSICIAN')")
    public List<RequestDto> find(@RequestParam(required = false) String patientId,
            @RequestParam(required = false) RequestStatus status, @RequestParam(required = false) String priority) {
        return requests.find(new RequestFilter(patientId, status, priority));
    }

    @GetMapping("/pending")
    @PreAuthorize("hasRole('ADMISSIONS')")
    public List<RequestDto> pending() {
        return requests.getPendingForScheduling();
    }

    @ExceptionHandler(InvalidRequestException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> invalidRequest(InvalidRequestException failure) {
        return Map.of("error", "bad_request", "message", failure.getMessage(), "field", failure.field());
    }
}
