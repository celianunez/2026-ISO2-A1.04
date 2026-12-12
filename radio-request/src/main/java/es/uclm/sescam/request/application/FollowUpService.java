package es.uclm.sescam.request.application;

import es.uclm.sescam.audit.api.AuditResult;
import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.catalogue.api.ICatalogueService;
import es.uclm.sescam.catalogue.api.TestTypeDto;
import es.uclm.sescam.common.api.CurrentUser;
import es.uclm.sescam.common.api.ForbiddenOperationException;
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
import es.uclm.sescam.request.api.InvalidRequestException;
import es.uclm.sescam.request.api.NewFollowUpSeriesDto;
import es.uclm.sescam.request.api.PlannedFollowUpDto;
import es.uclm.sescam.request.api.SeriesStatus;
import es.uclm.sescam.request.domain.DiagnosticRequest;
import es.uclm.sescam.request.domain.FollowUpOccurrence;
import es.uclm.sescam.request.domain.FollowUpSeries;
import es.uclm.sescam.request.infrastructure.DiagnosticRequestRepository;
import es.uclm.sescam.request.infrastructure.FollowUpOccurrenceRepository;
import es.uclm.sescam.request.infrastructure.FollowUpSeriesRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Implements the follow-up series of CU-07-S (D-51) for {@link RequestService}, which checks the roles and the
 * transactions of the public operations: create, modify, suspend and list the series of the physician, and create the
 * requests whose date has come.
 *
 * <p>A request of a series is created as in CU-06: {@code PENDING_APPOINTMENT}, owned by the physician of the series
 * (D-47), and audited (D-10). The timer creates it without a session, so its audit entry has the actor
 * {@link #SYSTEM}. A date gets one request and only one: the series counts its generated dates under optimistic
 * locking and the database allows one occurrence per position.
 */
@Service
public class FollowUpService {

    static final String CREATE_SERIES = "CREATE_SERIES";
    static final String MODIFY_SERIES = "MODIFY_SERIES";
    static final String SUSPEND_SERIES = "SUSPEND_SERIES";

    /** Actor of the requests created by the timer of {@code radio-jobs}, which has no user session. */
    static final UserRef SYSTEM = new UserRef("system", "Follow-up timer", null);

    private static final Logger log = LoggerFactory.getLogger(FollowUpService.class);

    private final FollowUpSeriesRepository series;
    private final FollowUpOccurrenceRepository occurrences;
    private final DiagnosticRequestRepository requests;
    private final IPatientService patients;
    private final ICatalogueService catalogue;
    private final IConfigurationService configuration;
    private final IAuditService audit;
    private final Clock clock;
    private final TransactionTemplate eachSeries;

    @Autowired
    public FollowUpService(FollowUpSeriesRepository series, FollowUpOccurrenceRepository occurrences,
            DiagnosticRequestRepository requests, IPatientService patients, ICatalogueService catalogue,
            IConfigurationService configuration, IAuditService audit, ObjectProvider<Clock> clocks,
            PlatformTransactionManager transactions) {
        this.series = series;
        this.occurrences = occurrences;
        this.requests = requests;
        this.patients = patients;
        this.catalogue = catalogue;
        this.configuration = configuration;
        this.audit = audit;
        this.clock = clocks.getIfUnique(() -> Clock.system(ZoneId.of("Europe/Madrid")));
        this.eachSeries = new TransactionTemplate(transactions);
        this.eachSeries.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Transactional
    FollowUpSeriesDto create(NewFollowUpSeriesDto order) {
        NewFollowUpSeriesDto input = order == null
                ? new NewFollowUpSeriesDto(null, null, null, null, null, null, null, null, null) : order;
        String patientId = required("patientId", input.patientId(), "The patient is required", 192);
        String testTypeCode = required("testTypeCode", input.testTypeCode(), "The test type is required", 64)
                .toUpperCase(Locale.ROOT);
        String indication = required("clinicalIndication", input.clinicalIndication(),
                "The clinical indication is required", DiagnosticRequest.MAX_TEXT_LENGTH);
        String justification = required("justification", input.justification(), "The justification is required",
                DiagnosticRequest.MAX_TEXT_LENGTH);
        String priority = required("priority", input.priority(), "The priority is required", 64);

        requireActivePatient(patientId);
        requireSuitableTestType(testTypeCode);
        PriorityLevelDto level = configuration.getPriorityLevels().stream()
                .filter(candidate -> candidate.code().equalsIgnoreCase(priority))
                .findFirst()
                .orElseThrow(() -> new InvalidRequestException("priority",
                        "The priority " + priority + " is not a configured level"));
        Period interval = requirePositive(input.interval());
        LocalDate firstDate = input.firstDate();
        if (firstDate == null) {
            throw new InvalidRequestException("firstDate", "The first date is required");
        }
        if (firstDate.isBefore(today())) {
            throw new InvalidRequestException("firstDate", "The first date cannot be in the past");
        }
        requireOneEnd(input.repetitions(), input.endDate(), 1, firstDate);

        UserRef physician = physician();
        FollowUpSeries created = new FollowUpSeries(patientId, testTypeCode, indication, justification, level.code(),
                interval, firstDate, input.repetitions(), input.endDate(), physician.id(), clock.instant());
        requireWithinMaximum(created, input.repetitions());
        series.saveAndFlush(created);
        audit.recordInCurrentTransaction(physician, CREATE_SERIES, resource(created));
        generateDue(created, physician);
        return toDto(created);
    }

    @Transactional
    FollowUpSeriesDto modify(long seriesId, FollowUpChangeDto change) {
        FollowUpSeries found = requireOwnSeries(seriesId, MODIFY_SERIES);
        if (found.getStatus() == SeriesStatus.SUSPENDED) {
            throw new InvalidRequestException("status", "A suspended series cannot be modified");
        }
        FollowUpChangeDto input = change == null ? new FollowUpChangeDto(null, null, null) : change;
        Period interval = requirePositive(input.interval());
        requireOneEnd(input.repetitions(), input.endDate(), Math.max(1, found.getGenerated()), found.getFirstDate());
        List<FollowUpOccurrence> generated = occurrences.findBySeriesIdOrderByIndexAsc(seriesId);
        LocalDate last = generated.isEmpty() ? null : generated.get(generated.size() - 1).getDate();
        found.changeRecurrence(interval, input.repetitions(), input.endDate(), last);
        requireWithinMaximum(found, input.repetitions());
        if (hasDueDate(found)) {   // D-60(4): only an active patient gets the requests that the change makes due.
            requireActivePatient(found.getPatientId());
        }
        UserRef physician = physician();
        audit.recordInCurrentTransaction(physician, MODIFY_SERIES, resource(found));
        generateDue(found, physician);
        return toDto(found);
    }

    @Transactional
    FollowUpSeriesDto suspend(long seriesId) {
        FollowUpSeries found = requireOwnSeries(seriesId, SUSPEND_SERIES);
        if (found.getStatus() == SeriesStatus.FINISHED) {
            throw new InvalidRequestException("status", "A finished series cannot be suspended");
        }
        if (found.getStatus() == SeriesStatus.ACTIVE) {
            found.suspend();
            audit.recordInCurrentTransaction(physician(), SUSPEND_SERIES, resource(found));
        }
        return toDto(found);
    }

    @Transactional(readOnly = true)
    List<FollowUpSeriesDto> findMine() {
        UserRef physician = physician();
        List<FollowUpSeries> mine = series.findByPhysicianIdOrderByCreatedAtDescIdDesc(physician.id());
        mine.forEach(one -> audit.record(physician, RequestService.READ, resource(one)));
        return mine.stream().map(this::toDto).toList();
    }

    /**
     * The follow-up calendar of the patient of the session (CU-05, D-65): their active series, oldest first, with
     * the planned dates still to come.
     *
     * <p>Every read of clinical data is audited (D-10): one {@code READ} entry per series returned.
     */
    @Transactional(readOnly = true)
    List<FollowUpCalendarEntryDto> calendarForPatient() {
        UserRef patient = RequestService.patientActor();
        LocalDate today = today();
        List<FollowUpCalendarEntryDto> entries = series
                .findByPatientIdAndStatusOrderByCreatedAtAscIdAsc(patient.id(), SeriesStatus.ACTIVE).stream()
                .map(one -> toCalendarEntry(one, today))
                .filter(dto -> !dto.plannedDates().isEmpty())
                .toList();
        entries.forEach(entry -> audit.record(patient, RequestService.READ,
                resource(entry.seriesId(), patient.id())));
        return entries;
    }

    /**
     * Creates the requests of every active series whose date has come. Each series runs in its own transaction, so
     * a failure only rolls back that series (E5): it is logged and the next run creates what is missing.
     *
     * @return the number of requests created
     */
    int generateDue() {
        int created = 0;
        for (Long seriesId : series.findIdsByStatus(SeriesStatus.ACTIVE)) {
            try {
                Integer count = eachSeries.execute(status -> series.findById(seriesId)
                        .filter(found -> found.getStatus() == SeriesStatus.ACTIVE)
                        .map(found -> {
                            if (hasDueDate(found)) {
                                requireActivePatient(found.getPatientId());
                            }
                            return generateDue(found, SYSTEM);
                        })
                        .orElse(0));
                created += count == null ? 0 : count;
            } catch (RuntimeException failure) {
                log.warn("Follow-up series {} not generated, retried on the next run: {}", seriesId,
                        failure.getMessage());
            }
        }
        return created;
    }

    /** Creates, in the current transaction, the requests of the dates of the series that have come. */
    private int generateDue(FollowUpSeries one, UserRef actor) {
        int created = 0;
        LocalDate today = today();
        Optional<LocalDate> next = one.nextDate();
        while (next.isPresent() && !next.get().isAfter(today)) {
            DiagnosticRequest request = requests.saveAndFlush(new DiagnosticRequest(one.getPatientId(),
                    one.getTestTypeCode(), one.getClinicalIndication(), one.getJustification(), one.getPriority(),
                    one.getPhysicianId(), clock.instant()));
            int index = one.recordGenerated();
            occurrences.saveAndFlush(new FollowUpOccurrence(one.getId(), index, next.get(), request.getId()));
            audit.recordInCurrentTransaction(actor, RequestService.CREATE, RequestService.resource(request));
            created++;
            next = one.nextDate();
        }
        series.saveAndFlush(one);
        return created;
    }

    /** Whether the next date of the series has already come, so a request would be created now. */
    private boolean hasDueDate(FollowUpSeries one) {
        return one.nextDate().filter(date -> !date.isAfter(today())).isPresent();
    }

    private FollowUpSeriesDto toDto(FollowUpSeries one) {
        List<PlannedFollowUpDto> planned = new ArrayList<>();
        if (one.getId() != null) {
            occurrences.findBySeriesIdOrderByIndexAsc(one.getId()).forEach(occurrence ->
                    planned.add(new PlannedFollowUpDto(occurrence.getDate(), Optional.of(occurrence.getRequestId()))));
        }
        one.datesToCome().forEach(date -> planned.add(new PlannedFollowUpDto(date, Optional.empty())));
        return new FollowUpSeriesDto(one.getId() == null ? 0L : one.getId(), one.getPatientId(),
                one.getTestTypeCode(), one.getClinicalIndication(), one.getJustification(), one.getPriority(),
                one.getInterval(), one.getFirstDate(), one.getRepetitions(), one.getEndDate(), one.getStatus(),
                one.getPhysicianId(), one.getCreatedAt(), planned);
    }

    private FollowUpCalendarEntryDto toCalendarEntry(FollowUpSeries one, LocalDate today) {
        List<PlannedFollowUpDto> planned = new ArrayList<>();
        if (one.getId() != null) {
            occurrences.findBySeriesIdOrderByIndexAsc(one.getId()).forEach(occurrence -> {
                if (!occurrence.getDate().isBefore(today)) {
                    planned.add(new PlannedFollowUpDto(occurrence.getDate(), Optional.of(occurrence.getRequestId())));
                }
            });
        }
        one.datesToCome().forEach(date -> {
            if (!date.isBefore(today)) {
                planned.add(new PlannedFollowUpDto(date, Optional.empty()));
            }
        });
        return new FollowUpCalendarEntryDto(one.getId() == null ? 0L : one.getId(), one.getTestTypeCode(),
                one.getStatus(), planned);
    }

    private FollowUpSeries requireOwnSeries(long seriesId, String action) {
        FollowUpSeries found = series.findById(seriesId)
                .orElseThrow(() -> new NotFoundException("No follow-up series with id " + seriesId));
        UserRef physician = physician();
        if (!physician.id().equals(found.getPhysicianId())) {
            audit.record(physician, action, resource(found), AuditResult.FAILURE);
            throw new ForbiddenOperationException("Only the physician who ordered the series can change it");
        }
        return found;
    }

    private void requireActivePatient(String patientId) {
        Optional<PatientDto> patient;
        try {
            patient = patients.findById(patientId);
        } catch (InvalidPatientException invalid) {
            throw new InvalidRequestException("patientId", invalid.getMessage());
        }
        PatientDto found = patient.orElseThrow(() -> new NotFoundException("No patient with identifier " + patientId));
        if (!found.active()) {
            throw new InvalidRequestException("patientId", "The patient " + patientId + " is not active");
        }
    }

    private void requireSuitableTestType(String testTypeCode) {
        boolean suitable = catalogue.isRequestable(testTypeCode) && catalogue.findTestType(testTypeCode)
                .map(TestTypeDto::suitableForFollowUp).orElse(false);
        if (!suitable) {
            throw new InvalidRequestException("testTypeCode",
                    "The test type " + testTypeCode + " cannot be requested for follow-up");
        }
    }

    private static Period requirePositive(Period interval) {
        if (interval == null) {
            throw new InvalidRequestException("interval", "The interval is required");
        }
        if (interval.isNegative() || interval.isZero()) {
            throw new InvalidRequestException("interval", "The interval must be positive");
        }
        return interval;
    }

    /** Exactly one of the repetitions and the end date, the repetitions at least the minimum, the end not early. */
    private static void requireOneEnd(Integer repetitions, LocalDate endDate, int minimum, LocalDate firstDate) {
        if ((repetitions == null) == (endDate == null)) {
            throw new InvalidRequestException("repetitions",
                    "Give either the number of repetitions or the end date, not both");
        }
        if (repetitions != null && repetitions < minimum) {
            throw new InvalidRequestException("repetitions", minimum == 1
                    ? "The number of repetitions must be at least 1"
                    : "The number of repetitions cannot be lower than the " + minimum + " requests already generated");
        }
        if (endDate != null && endDate.isBefore(firstDate)) {
            throw new InvalidRequestException("endDate", "The end date cannot be before the first date");
        }
    }

    private static void requireWithinMaximum(FollowUpSeries one, Integer repetitions) {
        if (one.exceedsMaximum()) {
            throw new InvalidRequestException(repetitions != null ? "repetitions" : "endDate",
                    "A series cannot have more than " + FollowUpSeries.MAX_DATES + " dates");
        }
    }

    private LocalDate today() {
        return LocalDate.now(clock);
    }

    private static UserRef physician() {
        String id = CurrentUser.requireUserId();
        return new UserRef(id, id, Role.PHYSICIAN);
    }

    /** Under the patient, so CU-19 finds it with the patient filter (D-38), unless it does not fit. */
    private static String resource(FollowUpSeries one) {
        return resource(one.getId(), one.getPatientId());
    }

    private static String resource(long seriesId, String patientId) {
        String suffix = "follow-up/" + seriesId;
        String path = "patient/" + patientId + "/" + suffix;
        return path.length() <= IAuditService.MAX_RESOURCE_LENGTH ? path : suffix;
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
}
