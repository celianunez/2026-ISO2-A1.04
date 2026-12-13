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
import es.uclm.sescam.request.api.FollowUpCalendarEntryDto;
import es.uclm.sescam.request.api.FollowUpChangeDto;
import es.uclm.sescam.request.api.FollowUpSeriesDto;
import es.uclm.sescam.request.api.IRequestService;
import es.uclm.sescam.request.api.InvalidRequestException;
import es.uclm.sescam.request.api.NewFollowUpSeriesDto;
import es.uclm.sescam.request.api.NewRequestDto;
import es.uclm.sescam.request.api.RequestDto;
import es.uclm.sescam.request.api.RequestFilter;
import es.uclm.sescam.request.api.RequestOwnershipDto;
import es.uclm.sescam.request.api.RequestStatus;
import es.uclm.sescam.request.domain.DiagnosticRequest;
import es.uclm.sescam.request.domain.PriorityChange;
import es.uclm.sescam.request.infrastructure.DiagnosticRequestRepository;
import es.uclm.sescam.request.infrastructure.PriorityChangeRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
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
    static final String PERFORM = "PERFORM";
    static final String REPORT = "REPORT";
    static final String CHANGE_PRIORITY = "CHANGE_PRIORITY";
    static final String READ = "READ";

    /** Role an actor is recorded with when they have several, from the most specific to CU-06 to the least. */
    private static final List<Role> ROLE_PREFERENCE = List.of(Role.PHYSICIAN, Role.ADMISSIONS, Role.ADMINISTRATOR,
            Role.PATIENT);

    private final DiagnosticRequestRepository requests;
    private final PriorityChangeRepository priorityChanges;
    private final IPatientService patients;
    private final ICatalogueService catalogue;
    private final IConfigurationService configuration;
    private final IAuditService audit;
    private final Clock clock;
    private final FollowUpService followUps;

    @Autowired
    public RequestService(DiagnosticRequestRepository requests, PriorityChangeRepository priorityChanges,
            IPatientService patients, ICatalogueService catalogue, IConfigurationService configuration,
            IAuditService audit, ObjectProvider<Clock> clocks, FollowUpService followUps) {
        this(requests, priorityChanges, patients, catalogue, configuration, audit,
                clocks.getIfUnique(() -> Clock.system(ZoneId.of("Europe/Madrid"))), followUps);
    }

    RequestService(DiagnosticRequestRepository requests, PriorityChangeRepository priorityChanges,
            IPatientService patients, ICatalogueService catalogue, IConfigurationService configuration,
            IAuditService audit, Clock clock, FollowUpService followUps) {
        this.requests = requests;
        this.priorityChanges = priorityChanges;
        this.patients = patients;
        this.catalogue = catalogue;
        this.configuration = configuration;
        this.audit = audit;
        this.clock = clock;
        this.followUps = followUps;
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
        return audited(requests.search(physicianId, blankToNull(filter.patientId()), filter.status(),
                configuredPriorityOrNull(filter.priority())));
    }

    /**
     * CU-08 E1: a priority filter must be a configured level (CU-17), matched ignoring case like in {@link #create};
     * an unknown one is rejected instead of giving an empty list. Blank means "no filter".
     */
    private String configuredPriorityOrNull(String priority) {
        String wanted = blankToNull(priority);
        if (wanted == null) {
            return null;
        }
        return configuration.getPriorityLevels().stream()
                .map(PriorityLevelDto::code)
                .filter(code -> code.equalsIgnoreCase(wanted))
                .findFirst()
                .orElseThrow(() -> new InvalidRequestException("priority",
                        "The priority " + wanted + " is not a configured level"));
    }

    @Override
    @PreAuthorize("hasRole('PATIENT')")
    public List<RequestDto> findMyRequestsAsPatient() {
        // D-59: the patient comes from the session and the physician filter of find() never applies.
        UserRef reader = actor(Role.PATIENT);
        List<DiagnosticRequest> found = requests.search(null, reader.id(), null, null);
        found.forEach(request -> audit.record(reader, READ, resource(request)));
        return found.stream().map(DiagnosticRequest::toDto).toList();
    }

    @Override
    public List<RequestDto> getPendingForScheduling() {
        Map<String, Integer> rankByCode = configuration.getPriorityLevels().stream()
                .collect(Collectors.toMap(PriorityLevelDto::code, PriorityLevelDto::rank, (first, second) -> first));
        Function<DiagnosticRequest, Integer> rank = request -> rankByCode.getOrDefault(request.getPriority(),
                Integer.MAX_VALUE);
        // The repository returns the oldest first; the sort is stable, so equal ranks keep that order.
        return audited(requests.findByStatusOrderByCreatedAtAscIdAsc(RequestStatus.PENDING_APPOINTMENT).stream()
                .sorted(Comparator.comparing(rank))
                .toList());
    }

    @Override
    public Optional<RequestDto> findById(long requestId) {
        Optional<DiagnosticRequest> request = requests.findById(requestId);
        request.ifPresent(this::auditRead);
        return request.map(DiagnosticRequest::toDto);
    }

    /** Not audited: no clinical text, and the caller audits the access it decides (D-67). */
    @Override
    public Optional<RequestOwnershipDto> findOwnership(long requestId) {
        return requests.findById(requestId).map(request -> new RequestOwnershipDto(request.getId(),
                request.getPatientId(), request.toDto().physicianId(), request.getStatus()));
    }

    /** Every read of clinical data is audited (D-10): one {@code READ} entry per request returned. */
    private List<RequestDto> audited(List<DiagnosticRequest> found) {
        found.forEach(this::auditRead);
        return found.stream().map(DiagnosticRequest::toDto).toList();
    }

    /** The patient of the request reading it is recorded as {@code PATIENT}, whatever other roles they have (D-67). */
    private void auditRead(DiagnosticRequest request) {
        UserRef reader = readerOrNull();
        if (reader != null && reader.id().equals(request.getPatientId())
                && CurrentUser.findRoles().contains(Role.PATIENT)) {
            reader = new UserRef(reader.id(), reader.displayName(), Role.PATIENT);
        }
        audit.record(reader, READ, resource(request));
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

    @Override
    @Transactional
    public void markPerformed(long requestId) {
        DiagnosticRequest request = requireRequest(requestId);
        request.perform();
        audit.recordInCurrentTransaction(actor(Role.PHYSICIAN), PERFORM, resource(request));
    }

    @Override
    @Transactional
    @PreAuthorize("hasRole('ADMISSIONS')")
    public RequestDto changePriority(long requestId, String priority, String justification) {
        DiagnosticRequest request = requireRequest(requestId);
        String reason = required("justification", justification, "The justification is required",
                PriorityChange.MAX_JUSTIFICATION_LENGTH);
        String wanted = required("priority", priority, "The priority is required", 64);
        PriorityLevelDto level = configuration.getPriorityLevels().stream()
                .filter(candidate -> candidate.code().equalsIgnoreCase(wanted))
                .findFirst()
                .orElseThrow(() -> new InvalidRequestException("priority",
                        "The priority " + wanted + " is not a configured level"));
        if (request.getStatus() != RequestStatus.PENDING_APPOINTMENT) {
            throw new InvalidRequestException("status", "The request is " + request.getStatus()
                    + ", not waiting for an appointment");
        }
        String previous = request.changePriority(level.code());
        UserRef actor = actor(Role.ADMISSIONS);
        priorityChanges.save(new PriorityChange(request.getId(), previous, level.code(), reason, actor.id(),
                clock.instant()));
        audit.recordInCurrentTransaction(actor, CHANGE_PRIORITY, resource(request));
        return request.toDto();
    }

    // ----- Follow-up series (CU-07-S, D-51): the rules are in FollowUpService. -----

    @Override
    @Transactional
    @PreAuthorize("hasRole('PHYSICIAN')")
    public FollowUpSeriesDto createFollowUpSeries(NewFollowUpSeriesDto series) {
        return followUps.create(series);
    }

    @Override
    @Transactional
    @PreAuthorize("hasRole('PHYSICIAN')")
    public FollowUpSeriesDto modifySeries(long seriesId, FollowUpChangeDto change) {
        return followUps.modify(seriesId, change);
    }

    @Override
    @Transactional
    @PreAuthorize("hasRole('PHYSICIAN')")
    public FollowUpSeriesDto suspendSeries(long seriesId) {
        return followUps.suspend(seriesId);
    }

    @Override
    @PreAuthorize("hasRole('PHYSICIAN')")
    public List<FollowUpSeriesDto> findMySeries() {
        return followUps.findMine();
    }

    /** No role: the timer of {@code radio-jobs} calls it without a session. Each series has its own transaction. */
    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public int generateDueFollowUps() {
        return followUps.generateDue();
    }

    @Override
    @PreAuthorize("hasRole('PATIENT')")
    public List<FollowUpCalendarEntryDto> getFollowUpCalendar() {
        return followUps.calendarForPatient();
    }

    @Override
    @Transactional
    public void markReported(long requestId) {
        DiagnosticRequest request = requireRequest(requestId);
        request.report();
        audit.recordInCurrentTransaction(actor(Role.PHYSICIAN), REPORT, resource(request));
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
    static String resource(DiagnosticRequest request) {
        String underPatient = "patient/" + request.getPatientId() + "/request/" + request.getId();
        return underPatient.length() <= IAuditService.MAX_RESOURCE_LENGTH ? underPatient : "request/" + request.getId();
    }

    /** The user of the session, acting with the given role when they have it. */
    private static UserRef actor(Role preferred) {
        String id = CurrentUser.requireUserId();
        Set<Role> roles = CurrentUser.findRoles();
        Role role = roles.contains(preferred) ? preferred : firstRole(roles);
        return new UserRef(id, id, role);
    }

    static UserRef patientActor() {
        String id = CurrentUser.requireUserId();
        return new UserRef(id, id, Role.PATIENT);
    }

    /**
     * The authenticated user who reads, or {@code null} when another module reads without a session (for example a
     * job); the audit log records that entry without a user, as {@code radio-patient} does.
     */
    private static UserRef readerOrNull() {
        return CurrentUser.findUserId()
                .map(id -> new UserRef(id, id, firstRole(CurrentUser.findRoles())))
                .orElse(null);
    }

    private static Role firstRole(Set<Role> roles) {
        return ROLE_PREFERENCE.stream().filter(roles::contains).findFirst().orElse(null);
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
