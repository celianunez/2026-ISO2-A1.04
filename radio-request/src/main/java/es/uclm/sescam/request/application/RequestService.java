package es.uclm.sescam.request.application;

import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.catalogue.api.ICatalogueService;
import es.uclm.sescam.common.api.CurrentUser;
import es.uclm.sescam.common.api.NotFoundException;
import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.common.api.UserRef;
import es.uclm.sescam.configuration.api.IConfigurationService;
import es.uclm.sescam.configuration.api.PriorityLevelDto;
import es.uclm.sescam.patient.api.IPatientService;
import es.uclm.sescam.patient.api.InvalidPatientException;
import es.uclm.sescam.patient.api.PatientDto;
import es.uclm.sescam.request.api.IRequestService;
import es.uclm.sescam.request.api.InvalidRequestException;
import es.uclm.sescam.request.api.NewRequestDto;
import es.uclm.sescam.request.api.RequestDto;
import es.uclm.sescam.request.api.RequestFilter;
import es.uclm.sescam.request.api.RequestStatus;
import es.uclm.sescam.request.domain.DiagnosticRequest;
import es.uclm.sescam.request.infrastructure.DiagnosticRequestRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Implements the diagnostic requests (CU-06-S): creation with every check of the client repeated on the server, the
 * lists of the physician and of admissions, and the transitions used by CU-13, CU-01 and CU-26 (D-07).
 */
@Service
@Transactional(readOnly = true)
public class RequestService implements IRequestService {

    static final String CREATE = "CREATE";
    static final String SCHEDULE = "SCHEDULE";
    static final String UNSCHEDULE = "UNSCHEDULE";

    private final DiagnosticRequestRepository requests;
    private final IPatientService patients;
    private final ICatalogueService catalogue;
    private final IConfigurationService configuration;
    private final IAuditService audit;
    private final Clock clock;

    @Autowired
    public RequestService(DiagnosticRequestRepository requests, IPatientService patients, ICatalogueService catalogue,
            IConfigurationService configuration, IAuditService audit, ObjectProvider<Clock> clocks) {
        this(requests, patients, catalogue, configuration, audit,
                clocks.getIfUnique(() -> Clock.system(ZoneId.of("Europe/Madrid"))));
    }

    RequestService(DiagnosticRequestRepository requests, IPatientService patients, ICatalogueService catalogue,
            IConfigurationService configuration, IAuditService audit, Clock clock) {
        this.requests = requests;
        this.patients = patients;
        this.catalogue = catalogue;
        this.configuration = configuration;
        this.audit = audit;
        this.clock = clock;
    }

    @Override
    @Transactional
    @PreAuthorize("hasRole('PHYSICIAN')")
    public RequestDto create(NewRequestDto request) {
        NewRequestDto input = request == null ? new NewRequestDto(null, null, null, null, null) : request;
        String patientId = required("patientId", input.patientId(), "The patient is required", 192);
        String testTypeCode = required("testTypeCode", input.testTypeCode(), "The test type is required", 64)
                .toUpperCase(Locale.ROOT);
        String indication = required("clinicalIndication", input.clinicalIndication(),
                "The clinical indication is required", DiagnosticRequest.MAX_TEXT_LENGTH);
        String justification = required("justification", input.justification(), "The justification is required",
                DiagnosticRequest.MAX_TEXT_LENGTH);
        String priority = required("priority", input.priority(), "The priority is required", 64);

        requireActivePatient(patientId);
        if (!catalogue.isRequestable(testTypeCode)) {
            throw new InvalidRequestException("testTypeCode", "The test type " + testTypeCode + " cannot be requested");
        }
        PriorityLevelDto level = configuration.getPriorityLevels().stream()
                .filter(candidate -> candidate.code().equalsIgnoreCase(priority))
                .findFirst()
                .orElseThrow(() -> new InvalidRequestException("priority",
                        "The priority " + priority + " is not a configured level"));

        DiagnosticRequest created = requests.saveAndFlush(new DiagnosticRequest(patientId, testTypeCode, indication,
                justification, level.code(), CurrentUser.requireUserId(), clock.instant()));
        audit.recordInCurrentTransaction(actor(Role.PHYSICIAN), CREATE, resource(created));
        return created.toDto();
    }

    @Override
    public List<RequestDto> find(RequestFilter filters) {
        RequestFilter filter = filters == null ? RequestFilter.all() : filters;
        // HU-08: a physician only sees the requests they prescribed.
        String physicianId = CurrentUser.hasRole(Role.PHYSICIAN) ? CurrentUser.requireUserId() : null;
        return requests.search(physicianId, blankToNull(filter.patientId()), filter.status(),
                        blankToNull(filter.priority())).stream()
                .map(DiagnosticRequest::toDto)
                .toList();
    }

    @Override
    public List<RequestDto> getPendingForScheduling() {
        Map<String, Integer> rankByCode = configuration.getPriorityLevels().stream()
                .collect(Collectors.toMap(PriorityLevelDto::code, PriorityLevelDto::rank, (first, second) -> first));
        Function<DiagnosticRequest, Integer> rank = request -> rankByCode.getOrDefault(request.getPriority(),
                Integer.MAX_VALUE);
        // The repository returns the oldest first; the sort is stable, so equal ranks keep that order.
        return requests.findByStatusOrderByCreatedAtAscIdAsc(RequestStatus.PENDING_APPOINTMENT).stream()
                .sorted(Comparator.comparing(rank))
                .map(DiagnosticRequest::toDto)
                .toList();
    }

    @Override
    public Optional<RequestDto> findById(long requestId) {
        return requests.findById(requestId).map(DiagnosticRequest::toDto);
    }

    @Override
    @Transactional
    public void markScheduled(long requestId) {
        DiagnosticRequest request = requireRequest(requestId);
        request.schedule();
        audit.recordInCurrentTransaction(actor(Role.ADMISSIONS), SCHEDULE, resource(request));
    }

    @Override
    @Transactional
    public void markUnscheduled(long requestId) {
        DiagnosticRequest request = requireRequest(requestId);
        request.unschedule();
        audit.recordInCurrentTransaction(actor(Role.ADMISSIONS), UNSCHEDULE, resource(request));
    }

    private void requireActivePatient(String patientId) {
        Optional<PatientDto> patient;
        try {
            patient = patients.findById(patientId);
        } catch (InvalidPatientException invalid) {
            throw new InvalidRequestException("patientId", invalid.getMessage());
        }
        if (patient.isEmpty()) {
            throw new InvalidRequestException("patientId", "No patient with identifier " + patientId);
        }
        if (!patient.get().active()) {
            throw new InvalidRequestException("patientId", "The patient " + patientId + " is not active");
        }
    }

    private DiagnosticRequest requireRequest(long requestId) {
        return requests.findById(requestId)
                .orElseThrow(() -> new NotFoundException("No request with id " + requestId));
    }

    /**
     * Resource of the audit entry: under the patient, so CU-19 finds it with the patient filter (D-38), unless it
     * does not fit in {@link IAuditService#MAX_RESOURCE_LENGTH}.
     */
    private static String resource(DiagnosticRequest request) {
        String underPatient = "patient/" + request.getPatientId() + "/request/" + request.getId();
        return underPatient.length() <= IAuditService.MAX_RESOURCE_LENGTH ? underPatient : "request/" + request.getId();
    }

    /** The user of the session, acting with the given role when they have it. */
    private static UserRef actor(Role preferred) {
        String id = CurrentUser.requireUserId();
        Set<Role> roles = CurrentUser.findRoles();
        Role role = roles.contains(preferred) ? preferred : roles.stream().findFirst().orElse(null);
        return new UserRef(id, id, role);
    }

    private static String required(String field, String value, String message, int maxLength) {
        String text = value == null ? "" : value.strip();
        if (text.isEmpty()) {
            throw new InvalidRequestException(field, message);
        }
        if (text.length() > maxLength) {
            throw new InvalidRequestException(field, "The " + field + " is too long");
        }
        return text;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
