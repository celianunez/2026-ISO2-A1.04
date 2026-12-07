package es.uclm.sescam.execution.web;

import es.uclm.sescam.execution.api.ExecutionData;
import es.uclm.sescam.execution.api.ExecutionDto;
import es.uclm.sescam.execution.api.ExecutionRejectedException;
import es.uclm.sescam.execution.api.IncidentData;
import es.uclm.sescam.execution.api.IncidentDto;
import es.uclm.sescam.execution.api.InvalidExecutionException;
import es.uclm.sescam.execution.application.ExecutionService;
import es.uclm.sescam.execution.application.ScheduledRequestView;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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
 * REST access of the physician to CU-10, with the paths of the client {@code static/cu-10/}. Only physicians reach it
 * ({@code @PreAuthorize}, E4, D-09); the service checks the role again and that the request is theirs (D-47).
 * A rejection carries its {@code reason} and invalid data its {@code field}, so the client can say what happened.
 */
@RestController
@RequestMapping("/api/executions")
@PreAuthorize("hasRole('PHYSICIAN')")
public class ExecutionController {

    private final ExecutionService executions;

    public ExecutionController(ExecutionService executions) {
        this.executions = executions;
    }

    /** The scheduled requests of the physician with their current appointment (step 1). */
    @GetMapping("/scheduled")
    public List<ScheduledRequestView> scheduled() {
        return executions.listScheduled();
    }

    /** Records the execution of an appointment and marks its request performed (steps 3–5). */
    @PostMapping("/appointments/{appointmentId}")
    @ResponseStatus(HttpStatus.CREATED)
    public ExecutionDto record(@PathVariable("appointmentId") long appointmentId,
            @RequestBody(required = false) ExecutionData body) {
        return executions.registerExecution(appointmentId, body);
    }

    /** Appends an incident to an execution (A1). */
    @PostMapping("/{executionId}/incidents")
    @ResponseStatus(HttpStatus.CREATED)
    public IncidentDto incident(@PathVariable("executionId") long executionId,
            @RequestBody(required = false) IncidentData body) {
        return executions.registerIncident(executionId, body);
    }

    /** The execution of a request with its incidents (A3), or 204 if it has none yet. */
    @GetMapping("/by-request/{requestId}")
    public ResponseEntity<ExecutionDto> byRequest(@PathVariable("requestId") long requestId) {
        return executions.getExecution(requestId).map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @ExceptionHandler(ExecutionRejectedException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> rejected(ExecutionRejectedException failure) {
        return Map.of("error", "bad_request", "reason", failure.reason().name(), "message", failure.getMessage());
    }

    @ExceptionHandler(InvalidExecutionException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> invalid(InvalidExecutionException failure) {
        return Map.of("error", "bad_request", "field", failure.field(), "message", failure.getMessage());
    }
}
