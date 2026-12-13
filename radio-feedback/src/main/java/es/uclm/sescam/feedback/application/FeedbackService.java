package es.uclm.sescam.feedback.application;

import es.uclm.sescam.audit.api.AuditResult;
import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.common.api.CurrentUser;
import es.uclm.sescam.common.api.ForbiddenOperationException;
import es.uclm.sescam.common.api.NotFoundException;
import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.common.api.UserRef;
import es.uclm.sescam.feedback.api.IFeedbackService;
import es.uclm.sescam.feedback.api.IncidentDto;
import es.uclm.sescam.feedback.api.InvalidFeedbackException;
import es.uclm.sescam.feedback.api.NewIncidentDto;
import es.uclm.sescam.feedback.api.SurveyAlreadyAnsweredException;
import es.uclm.sescam.feedback.api.SurveyAnswersDto;
import es.uclm.sescam.feedback.api.SurveyDto;
import es.uclm.sescam.feedback.domain.FeedbackIncident;
import es.uclm.sescam.feedback.domain.FeedbackSurvey;
import es.uclm.sescam.feedback.infrastructure.FeedbackIncidentRepository;
import es.uclm.sescam.feedback.infrastructure.FeedbackSurveyRepository;
import es.uclm.sescam.request.api.IRequestService;
import es.uclm.sescam.request.api.RequestDto;
import es.uclm.sescam.request.api.RequestOwnershipDto;
import es.uclm.sescam.request.api.RequestStatus;
import es.uclm.sescam.scheduling.api.AppointmentDto;
import es.uclm.sescam.scheduling.api.AppointmentOwnershipDto;
import es.uclm.sescam.scheduling.api.ISchedulingService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Implements the incidents and the satisfaction surveys of the patients (CU-04-S).
 *
 * <p>Every operation is for the patient of the session (health card number, D-44) and is allowed only to the patient
 * role (D-09). Every incident and survey written or read is audited (D-10): the writes are audited in the
 * transaction that stores them and the denied attempts are audited as failures, so they leave a trace even when the
 * transaction of the caller is rolled back.
 */
@Service
@Transactional(readOnly = true)
public class FeedbackService implements IFeedbackService {

    /** Action of the audit entries of the incidents and surveys that are stored. */
    static final String CREATE = "CREATE";

    /** Action of the audit entries of the incidents and surveys that are read. */
    static final String READ = "READ";

    /** The incidents of a patient, newest first; the identifier breaks the tie between two of the same instant. */
    private static final Comparator<RequestDto> BY_CREATION_DESC = Comparator
            .comparing(RequestDto::createdAt, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(Comparator.comparingLong(RequestDto::id).reversed());

    private final FeedbackIncidentRepository incidents;
    private final FeedbackSurveyRepository surveys;
    private final IRequestService requests;
    private final ISchedulingService scheduling;
    private final IAuditService audit;
    private final Clock clock;

    /**
     * Creates the service used by Spring. Uses the application's {@link Clock} bean if there is exactly one,
     * otherwise the UTC system clock, so this module never forces {@code radio-app} to define a clock.
     *
     * @param incidents   store of the incidents
     * @param surveys     store of the surveys
     * @param requests    the completed tests of the patient (D-59)
     * @param scheduling  the appointments of the patient (D-49)
     * @param audit       the audit log (D-10)
     * @param clocks      provider of the application's clock, if any
     */
    @Autowired
    public FeedbackService(FeedbackIncidentRepository incidents, FeedbackSurveyRepository surveys,
            IRequestService requests, ISchedulingService scheduling, IAuditService audit, ObjectProvider<Clock> clocks) {
        this(incidents, surveys, requests, scheduling, audit, clocks.getIfUnique(Clock::systemUTC));
    }

    /**
     * Creates the service with an explicit clock (used by the tests).
     *
     * @param incidents  store of the incidents
     * @param surveys    store of the surveys
     * @param requests   the completed tests of the patient (D-59)
     * @param scheduling the appointments of the patient (D-49)
     * @param audit      the audit log (D-10)
     * @param clock      source of the timestamps
     */
    FeedbackService(FeedbackIncidentRepository incidents, FeedbackSurveyRepository surveys, IRequestService requests,
            ISchedulingService scheduling, IAuditService audit, Clock clock) {
        this.incidents = incidents;
        this.surveys = surveys;
        this.requests = requests;
        this.scheduling = scheduling;
        this.audit = audit;
        this.clock = clock;
    }

    @Override
    @Transactional
    @PreAuthorize("hasRole('PATIENT')")
    public IncidentDto submitIncident(NewIncidentDto incident) {
        UserRef actor = patient();
        NewIncidentDto input = incident == null ? new NewIncidentDto(null, Optional.empty()) : incident;
        String description = requiredDescription(input.description());
        Long appointmentId = input.appointmentId().orElse(null);
        if (appointmentId != null) {
            checkAppointment(actor, appointmentId);
        }
        FeedbackIncident stored = incidents.saveAndFlush(
                FeedbackIncident.create(actor.id(), description, appointmentId, clock.instant()));
        audit.recordInCurrentTransaction(actor, CREATE, incidentResource(actor.id(), stored.getId()));
        return stored.toDto();
    }

    @Override
    @PreAuthorize("hasRole('PATIENT')")
    public List<IncidentDto> getMyIncidents() {
        UserRef actor = patient();
        List<FeedbackIncident> found = incidents.findByPatientIdOrderByCreatedAtDescIdDesc(actor.id());
        found.forEach(incident -> audit.record(actor, READ, incidentResource(actor.id(), incident.getId())));
        return found.stream().map(FeedbackIncident::toDto).toList();
    }

    @Override
    @PreAuthorize("hasRole('PATIENT')")
    public List<RequestDto> getTestsAwaitingSurvey() {
        UserRef actor = patient();
        List<RequestDto> pending = requests.findMyRequestsAsPatient().stream()
                .filter(request -> isCompleted(request.status()))
                .filter(request -> !surveys.existsByRequestId(request.id()))
                .sorted(BY_CREATION_DESC)
                .toList();
        audit.record(actor, READ, patientResource(actor.id(), "survey"));
        return pending;
    }

    @Override
    @PreAuthorize("hasRole('PATIENT')")
    public List<AppointmentDto> getMyAppointments() {
        UserRef actor = patient();
        return scheduling.getPatientAppointmentsInAnyStatus(actor.id());
    }

    @Override
    @Transactional
    @PreAuthorize("hasRole('PATIENT')")
    public SurveyDto submitSurvey(long requestId, SurveyAnswersDto answers) {
        UserRef actor = patient();
        SurveyAnswersDto input = answers == null ? new SurveyAnswersDto(0, 0, 0, Optional.empty()) : answers;
        checkRating(input.punctuality(), "punctuality");
        checkRating(input.treatment(), "treatment");
        checkRating(input.information(), "information");
        String comment = optionalComment(input.comment());

        RequestOwnershipDto request = requests.findOwnership(requestId).orElseThrow(() -> {
            audit.record(actor, CREATE, surveyResource(actor.id(), requestId), AuditResult.FAILURE);
            return new NotFoundException("Request " + requestId + " was not found");
        });
        String resource = surveyResource(request.patientId(), requestId);
        if (!actor.id().equals(request.patientId())) {
            audit.record(actor, CREATE, resource, AuditResult.FAILURE);
            throw new ForbiddenOperationException("The request belongs to another patient");
        }
        if (!isCompleted(request.status())) {
            audit.record(actor, CREATE, resource, AuditResult.FAILURE);
            throw new InvalidFeedbackException("requestId", "The test " + requestId + " is not completed");
        }
        if (surveys.existsByRequestId(requestId)) {
            audit.record(actor, CREATE, resource, AuditResult.FAILURE);
            throw new SurveyAlreadyAnsweredException(requestId);
        }
        FeedbackSurvey stored;
        try {
            stored = surveys.saveAndFlush(
                    FeedbackSurvey.answer(requestId, actor.id(), input, comment, clock.instant()));
        } catch (DataIntegrityViolationException concurrentAnswer) {
            // Two answers of the same test arrived at the same time: the unique constraint of request_id decides.
            audit.record(actor, CREATE, resource, AuditResult.FAILURE);
            throw new SurveyAlreadyAnsweredException(requestId);
        }
        audit.recordInCurrentTransaction(actor, CREATE, resource);
        return stored.toDto();
    }

    /**
     * Checks that the appointment of an incident belongs to the patient of the session. It may be any appointment of
     * the patient, past or future and in any status (D-64); an appointment that does not exist and one of another
     * patient get the same answer, so the existence of another patient's appointment is not revealed (E1).
     *
     * <p>The ownership is checked with the unaudited lookup of the scheduling module (D-69, as D-67 for the
     * requests): the appointment of another patient is never read, so a denied access leaves no successful {@code READ}
     * of it in the audit log (D-10). This module records the access it denies, as a failure.
     */
    private void checkAppointment(UserRef actor, long appointmentId) {
        AppointmentOwnershipDto ownership = scheduling.findAppointmentOwnership(appointmentId).orElse(null);
        if (ownership != null && actor.id().equals(ownership.patientId())) {
            audit.recordInCurrentTransaction(actor, READ, appointmentResource(actor.id(), appointmentId));
            return;
        }
        String owner = ownership == null ? actor.id() : ownership.patientId();
        audit.record(actor, READ, appointmentResource(owner, appointmentId), AuditResult.FAILURE);
        throw new InvalidFeedbackException("appointmentId", "The appointment does not belong to the patient");
    }

    /** A test can be rated when it is performed or when its report is signed (A1 of CU-04). */
    private static boolean isCompleted(RequestStatus status) {
        return status == RequestStatus.PERFORMED || status == RequestStatus.REPORTED;
    }

    /** The description is mandatory and at most {@link IFeedbackService#MAX_DESCRIPTION_LENGTH} characters. */
    private static String requiredDescription(String description) {
        String text = description == null ? "" : description.strip();
        if (text.isEmpty()) {
            throw new InvalidFeedbackException("description", "The description is required");
        }
        if (text.length() > IFeedbackService.MAX_DESCRIPTION_LENGTH) {
            throw new InvalidFeedbackException("description", "The description is longer than "
                    + IFeedbackService.MAX_DESCRIPTION_LENGTH + " characters");
        }
        return text;
    }

    /** Every rating is between {@link IFeedbackService#MIN_RATING} and {@link IFeedbackService#MAX_RATING}. */
    private static void checkRating(int rating, String field) {
        if (rating < IFeedbackService.MIN_RATING || rating > IFeedbackService.MAX_RATING) {
            throw new InvalidFeedbackException(field, "The rating must be between " + IFeedbackService.MIN_RATING
                    + " and " + IFeedbackService.MAX_RATING);
        }
    }

    /** The comment is optional; a blank one is stored as none and a long one is rejected. */
    private static String optionalComment(Optional<String> comment) {
        String text = comment == null ? "" : comment.orElse("").strip();
        if (text.length() > IFeedbackService.MAX_COMMENT_LENGTH) {
            throw new InvalidFeedbackException("comment", "The comment is longer than "
                    + IFeedbackService.MAX_COMMENT_LENGTH + " characters");
        }
        return text.isEmpty() ? null : text;
    }

    /** The user of the session, acting with the patient role (D-44, D-59). */
    private static UserRef patient() {
        String id = CurrentUser.requireUserId();
        return new UserRef(id, id, Role.PATIENT);
    }

    /**
     * Resource of the audit entry: under the patient, so CU-19 finds it with the patient filter (D-38), unless it
     * does not fit in {@link IAuditService#MAX_RESOURCE_LENGTH}.
     */
    static String incidentResource(String patientId, Long incidentId) {
        String underPatient = "patient/" + patientId + "/incident/" + incidentId;
        return underPatient.length() <= IAuditService.MAX_RESOURCE_LENGTH ? underPatient : "incident/" + incidentId;
    }

    /** Resource of the audit entry of a survey, under the patient who answered it. */
    static String surveyResource(String patientId, long requestId) {
        return patientResource(patientId, "survey/" + requestId);
    }

    /** Resource of the audit entry of an appointment that is not the one of the patient of the session. */
    static String appointmentResource(String patientId, long appointmentId) {
        return patientResource(patientId, "appointment/" + appointmentId);
    }

    /** Resource of the audit entry under the patient, with the fallback when it is too long. */
    private static String patientResource(String patientId, String suffix) {
        String underPatient = "patient/" + patientId + "/" + suffix;
        return underPatient.length() <= IAuditService.MAX_RESOURCE_LENGTH ? underPatient : suffix;
    }
}
