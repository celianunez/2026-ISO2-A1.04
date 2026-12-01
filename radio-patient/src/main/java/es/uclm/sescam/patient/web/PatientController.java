package es.uclm.sescam.patient.web;

import es.uclm.sescam.common.api.NotFoundException;
import es.uclm.sescam.patient.api.DuplicatePatientException;
import es.uclm.sescam.patient.api.IPatientService;
import es.uclm.sescam.patient.api.InvalidPatientException;
import es.uclm.sescam.patient.api.PatientDataDto;
import es.uclm.sescam.patient.api.PatientDto;
import es.uclm.sescam.patient.api.PatientLookupDto;
import es.uclm.sescam.patient.api.PatientSearchCriteria;
import es.uclm.sescam.patient.api.Sex;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** Patient management endpoints for authenticated admissions staff. */
@RestController
@RequestMapping("/api/patients")
@PreAuthorize("hasRole('ADMISSIONS')")
public class PatientController {

    private final IPatientService patients;

    public PatientController(IPatientService patients) {
        this.patients = patients;
    }

    @GetMapping("/lookup/{identifier}")
    public PatientLookupDto lookUp(@PathVariable String identifier) {
        return patients.lookUp(identifier);
    }

    @GetMapping("/{identifier}")
    public PatientDto get(@PathVariable String identifier) {
        return patients.findById(identifier)
                .orElseThrow(() -> new NotFoundException("No patient with identifier " + identifier));
    }

    @GetMapping
    public List<PatientDto> search(@RequestParam(required = false) String text,
            @RequestParam(defaultValue = "false") boolean includeInactive) {
        return patients.search(new PatientSearchCriteria(text, includeInactive));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public PatientDto register(@RequestBody RegistrationBody body) {
        PatientDataDto data = new PatientDataDto(body.name(), body.birthDate(), body.sex(), body.address(), body.phone());
        return patients.register(body.identifier(), data);
    }

    @PutMapping("/{identifier}")
    public PatientDto update(@PathVariable String identifier, @RequestBody PatientDataDto data) {
        return patients.update(identifier, data);
    }

    @PostMapping("/{identifier}/deactivate")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deactivate(@PathVariable String identifier) {
        patients.deactivate(identifier);
    }

    @ExceptionHandler(InvalidPatientException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> invalidPatient(InvalidPatientException failure) {
        return Map.of("error", "bad_request", "message", failure.getMessage(), "field", failure.field());
    }

    @ExceptionHandler(DuplicatePatientException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> duplicatePatient(DuplicatePatientException failure) {
        return Map.of("error", "bad_request", "message", failure.getMessage(), "field", "identifier");
    }

    @ExceptionHandler(NotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public Map<String, String> patientNotFound(NotFoundException failure) {
        return Map.of("error", "not_found", "message", failure.getMessage());
    }

    public record RegistrationBody(String identifier, String name, LocalDate birthDate, Sex sex, String address,
            String phone) {
    }
}
