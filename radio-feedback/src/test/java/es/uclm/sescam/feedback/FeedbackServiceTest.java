package es.uclm.sescam.feedback;

import es.uclm.sescam.audit.api.AuditResult;
import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.common.api.ForbiddenOperationException;
import es.uclm.sescam.common.api.NotFoundException;
import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.common.api.UserRef;
import es.uclm.sescam.feedback.api.IFeedbackService;
import es.uclm.sescam.feedback.api.IncidentDto;
import es.uclm.sescam.feedback.api.IncidentStatus;
import es.uclm.sescam.feedback.api.InvalidFeedbackException;
import es.uclm.sescam.feedback.api.NewIncidentDto;
import es.uclm.sescam.feedback.api.SurveyAlreadyAnsweredException;
import es.uclm.sescam.feedback.api.SurveyAnswersDto;
import es.uclm.sescam.feedback.api.SurveyDto;
import es.uclm.sescam.feedback.domain.FeedbackIncident;
import es.uclm.sescam.feedback.infrastructure.FeedbackIncidentRepository;
import es.uclm.sescam.feedback.infrastructure.FeedbackSurveyRepository;
import es.uclm.sescam.request.api.IRequestService;
import es.uclm.sescam.request.api.RequestDto;
import es.uclm.sescam.request.api.RequestOwnershipDto;
import es.uclm.sescam.request.api.RequestStatus;
import es.uclm.sescam.scheduling.api.AppointmentDto;
import es.uclm.sescam.scheduling.api.AppointmentOwnershipDto;
import es.uclm.sescam.scheduling.api.AppointmentStatus;
import es.uclm.sescam.scheduling.api.ISchedulingService;
import es.uclm.sescam.scheduling.api.SlotDto;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * CU-04-S (#252): the incidents and the satisfaction surveys of the patient of the session, with every check of the
 * specification of #250 (the main flow, the alternatives A1 and A2 and the exceptions E1, E2 and E3) and the audit of
 * every read and every write (D-10).
 */
@SpringBootTest(classes = FeedbackTestApplication.class,
        properties = "spring.jpa.hibernate.ddl-auto=create-drop")
class FeedbackServiceTest {

    private static final String PATIENT = "DEMO-PATIENT-001";
    private static final String OTHER_PATIENT = "DEMO-PATIENT-002";
    private static final String PHYSICIAN = "DEMO-PHYSICIAN";
    private static final long APPOINTMENT = 31L;
    private static final long REQUEST = 7L;
    private static final UserRef ACTOR = new UserRef(PATIENT, PATIENT, Role.PATIENT);

    @Autowired
    private IFeedbackService feedback;
    @Autowired
    private FeedbackIncidentRepository incidents;
    @Autowired
    private FeedbackSurveyRepository surveys;
    @MockitoBean
    private IRequestService requests;
    @MockitoBean
    private ISchedulingService scheduling;
    @MockitoBean
    private IAuditService audit;

    @BeforeEach
    void prepare() {
        incidents.deleteAll();
        surveys.deleteAll();
        signInAs(PATIENT, Role.PATIENT);
    }

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    // ----- Incidents (steps 1 to 3 of CU-04) -----

    @Test
    @DisplayName("1: an incident of the patient is stored open and appears in their list")
    void storesTheIncidentAsOpenAndListsIt() {
        when(scheduling.findAppointmentOwnership(APPOINTMENT)).thenReturn(Optional.of(ownership(APPOINTMENT, PATIENT)));

        IncidentDto stored = feedback.submitIncident(
                new NewIncidentDto("  The room was dirty  ", Optional.of(APPOINTMENT)));

        assertThat(stored.id()).isPositive();
        assertThat(stored.patientId()).isEqualTo(PATIENT);
        assertThat(stored.description()).isEqualTo("The room was dirty");
        assertThat(stored.appointmentId()).contains(APPOINTMENT);
        assertThat(stored.status()).isEqualTo(IncidentStatus.OPEN);
        assertThat(stored.createdAt()).isEqualTo(FeedbackTestApplication.NOW);
        assertThat(feedback.getMyIncidents()).extracting(IncidentDto::id).containsExactly(stored.id());
        verify(audit).recordInCurrentTransaction(ACTOR, "CREATE", "patient/" + PATIENT + "/incident/" + stored.id());
        verify(audit).recordInCurrentTransaction(ACTOR, "READ", "patient/" + PATIENT + "/appointment/" + APPOINTMENT);
    }

    @Test
    @DisplayName("A1: an incident may be about no appointment at all")
    void storesAnIncidentWithoutAppointment() {
        IncidentDto stored = feedback.submitIncident(new NewIncidentDto("The waiting room was full", Optional.empty()));

        assertThat(stored.appointmentId()).isEmpty();
        assertThat(incidents.findAll()).hasSize(1);
        verifyNoInteractions(scheduling);
    }

    @Test
    @DisplayName("E1: a blank description is rejected and nothing is stored")
    void rejectsABlankDescription() {
        assertThatExceptionOfType(InvalidFeedbackException.class)
                .isThrownBy(() -> feedback.submitIncident(new NewIncidentDto("   ", Optional.empty())))
                .satisfies(failure -> assertThat(failure.field()).isEqualTo("description"));

        assertThat(incidents.findAll()).isEmpty();
    }

    @Test
    @DisplayName("E1: a description longer than 1,000 characters is rejected")
    void rejectsATooLongDescription() {
        String tooLong = "x".repeat(IFeedbackService.MAX_DESCRIPTION_LENGTH + 1);

        assertThatExceptionOfType(InvalidFeedbackException.class)
                .isThrownBy(() -> feedback.submitIncident(new NewIncidentDto(tooLong, Optional.empty())))
                .satisfies(failure -> assertThat(failure.field()).isEqualTo("description"));

        assertThat(incidents.findAll()).isEmpty();
    }

    @Test
    @DisplayName("E1: an appointment of another patient is rejected and the attempt is audited")
    void rejectsAnAppointmentOfAnotherPatient() {
        when(scheduling.findAppointmentOwnership(APPOINTMENT)).thenReturn(Optional.of(ownership(APPOINTMENT, OTHER_PATIENT)));

        assertThatExceptionOfType(InvalidFeedbackException.class)
                .isThrownBy(() -> feedback.submitIncident(new NewIncidentDto("The room was dirty",
                        Optional.of(APPOINTMENT))))
                .satisfies(failure -> assertThat(failure.field()).isEqualTo("appointmentId"));

        assertThat(incidents.findAll()).isEmpty();
        verify(audit).record(ACTOR, "READ", "patient/" + OTHER_PATIENT + "/appointment/" + APPOINTMENT,
                AuditResult.FAILURE);
        // The appointment of another patient is never read: a denied access leaves no successful read (D-10, D-69).
        verify(audit, never()).record(any(UserRef.class), eq("READ"), anyString());
        verify(scheduling, never()).findAppointmentById(anyLong());
    }

    @Test
    @DisplayName("E1: an appointment that does not exist gets the same answer as one of another patient")
    void rejectsAnAppointmentThatDoesNotExist() {
        when(scheduling.findAppointmentOwnership(APPOINTMENT)).thenReturn(Optional.empty());
        when(scheduling.findAppointmentOwnership(APPOINTMENT + 1))
                .thenReturn(Optional.of(ownership(APPOINTMENT + 1, OTHER_PATIENT)));

        Throwable missing = catchFailure(() -> feedback.submitIncident(
                new NewIncidentDto("The room was dirty", Optional.of(APPOINTMENT))));
        Throwable foreign = catchFailure(() -> feedback.submitIncident(
                new NewIncidentDto("The room was dirty", Optional.of(APPOINTMENT + 1))));

        assertThat(missing.getMessage()).isEqualTo(foreign.getMessage());
        assertThat(incidents.findAll()).isEmpty();
        verify(audit, never()).record(any(UserRef.class), eq("READ"), anyString());
    }

    @Test
    @DisplayName("A2: the list of incidents of the patient does not show the ones of another patient")
    void listsOnlyTheIncidentsOfThePatient() {
        incidents.save(FeedbackIncident.create(OTHER_PATIENT, "An incident of another patient", null,
                FeedbackTestApplication.NOW.minusSeconds(60)));
        incidents.save(FeedbackIncident.create(PATIENT, "My incident", null, FeedbackTestApplication.NOW));

        assertThat(feedback.getMyIncidents()).extracting(IncidentDto::description)
                .containsExactly("My incident");
    }

    @Test
    @DisplayName("the appointments of the patient are offered in any status, for the incident picker (D-69)")
    void listsTheAppointmentsOfThePatientInAnyStatus() {
        when(scheduling.getPatientAppointmentsInAnyStatus(PATIENT)).thenReturn(List.of(
                appointment(31L, PATIENT, AppointmentStatus.CANCELLED),
                appointment(32L, PATIENT, AppointmentStatus.BOOKED)));

        assertThat(feedback.getMyAppointments()).extracting(AppointmentDto::id).containsExactly(31L, 32L);
    }

    // ----- Surveys (alternative A1 of CU-04) -----

    @Test
    @DisplayName("A1: the completed tests without a survey are offered, newest first")
    void listsTheCompletedTestsWithoutSurvey() {
        when(requests.findMyRequestsAsPatient()).thenReturn(List.of(
                request(2L, RequestStatus.PERFORMED, FeedbackTestApplication.NOW.minusSeconds(3600)),
                request(3L, RequestStatus.REPORTED, FeedbackTestApplication.NOW),
                request(4L, RequestStatus.PENDING_APPOINTMENT, FeedbackTestApplication.NOW),
                request(5L, RequestStatus.CANCELLED, FeedbackTestApplication.NOW)));

        assertThat(feedback.getTestsAwaitingSurvey()).extracting(RequestDto::id).containsExactly(3L, 2L);
    }

    @Test
    @DisplayName("A1: a test whose survey is already answered is not offered again")
    void doesNotOfferATestThatIsAlreadyAnswered() {
        when(requests.findMyRequestsAsPatient()).thenReturn(
                List.of(request(REQUEST, RequestStatus.PERFORMED, FeedbackTestApplication.NOW)));
        when(requests.findOwnership(REQUEST)).thenReturn(Optional.of(ownership(REQUEST, PATIENT,
                RequestStatus.PERFORMED)));
        feedback.submitSurvey(REQUEST, new SurveyAnswersDto(4, 5, 3, Optional.empty()));

        assertThat(feedback.getTestsAwaitingSurvey()).isEmpty();
    }

    @Test
    @DisplayName("A1: the survey of a completed test is stored and audited")
    void storesTheSurveyOfACompletedTest() {
        when(requests.findOwnership(REQUEST)).thenReturn(Optional.of(ownership(REQUEST, PATIENT,
                RequestStatus.PERFORMED)));

        SurveyDto stored = feedback.submitSurvey(REQUEST, new SurveyAnswersDto(4, 5, 3, Optional.of("  Kind staff  ")));

        assertThat(stored.requestId()).isEqualTo(REQUEST);
        assertThat(stored.answers().punctuality()).isEqualTo(4);
        assertThat(stored.answers().treatment()).isEqualTo(5);
        assertThat(stored.answers().information()).isEqualTo(3);
        assertThat(stored.answers().comment()).contains("Kind staff");
        assertThat(stored.answeredAt()).isEqualTo(FeedbackTestApplication.NOW);
        verify(audit).recordInCurrentTransaction(ACTOR, "CREATE", "patient/" + PATIENT + "/survey/" + REQUEST);
    }

    @Test
    @DisplayName("E2: a second survey of the same test is rejected")
    void rejectsASecondSurveyOfTheSameTest() {
        when(requests.findOwnership(REQUEST)).thenReturn(Optional.of(ownership(REQUEST, PATIENT,
                RequestStatus.PERFORMED)));
        feedback.submitSurvey(REQUEST, new SurveyAnswersDto(4, 5, 3, Optional.empty()));

        assertThatExceptionOfType(SurveyAlreadyAnsweredException.class)
                .isThrownBy(() -> feedback.submitSurvey(REQUEST, new SurveyAnswersDto(1, 2, 3, Optional.empty())));
    }

    @Test
    @DisplayName("E2: the survey of a test of another patient is denied and audited")
    void rejectsTheSurveyOfARequestOfAnotherPatient() {
        when(requests.findOwnership(REQUEST)).thenReturn(Optional.of(ownership(REQUEST, OTHER_PATIENT,
                RequestStatus.PERFORMED)));

        assertThatThrownBy(() -> feedback.submitSurvey(REQUEST, new SurveyAnswersDto(4, 5, 3, Optional.empty())))
                .isInstanceOf(ForbiddenOperationException.class);

        assertThat(surveys.findAll()).isEmpty();
        verify(audit).record(ACTOR, "CREATE", "patient/" + OTHER_PATIENT + "/survey/" + REQUEST, AuditResult.FAILURE);
    }

    @Test
    @DisplayName("E2: the survey of a test that does not exist is a not found")
    void rejectsTheSurveyOfAnUnknownRequest() {
        when(requests.findOwnership(REQUEST)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> feedback.submitSurvey(REQUEST, new SurveyAnswersDto(4, 5, 3, Optional.empty())))
                .isInstanceOf(NotFoundException.class);

        assertThat(surveys.findAll()).isEmpty();
    }

    @Test
    @DisplayName("E2: the survey of a test that is not completed is rejected")
    void rejectsTheSurveyOfATestThatIsNotCompleted() {
        when(requests.findOwnership(REQUEST)).thenReturn(Optional.of(ownership(REQUEST, PATIENT,
                RequestStatus.SCHEDULED)));

        assertThatExceptionOfType(InvalidFeedbackException.class)
                .isThrownBy(() -> feedback.submitSurvey(REQUEST, new SurveyAnswersDto(4, 5, 3, Optional.empty())))
                .satisfies(failure -> assertThat(failure.field()).isEqualTo("requestId"));

        assertThat(surveys.findAll()).isEmpty();
    }

    @Test
    @DisplayName("E1: a rating out of range is rejected and names the question")
    void rejectsARatingOutOfRange() {
        when(requests.findOwnership(REQUEST)).thenReturn(Optional.of(ownership(REQUEST, PATIENT,
                RequestStatus.PERFORMED)));

        assertThatExceptionOfType(InvalidFeedbackException.class)
                .isThrownBy(() -> feedback.submitSurvey(REQUEST, new SurveyAnswersDto(0, 5, 3, Optional.empty())))
                .satisfies(failure -> assertThat(failure.field()).isEqualTo("punctuality"));
        assertThatExceptionOfType(InvalidFeedbackException.class)
                .isThrownBy(() -> feedback.submitSurvey(REQUEST, new SurveyAnswersDto(4, 6, 3, Optional.empty())))
                .satisfies(failure -> assertThat(failure.field()).isEqualTo("treatment"));
        assertThatExceptionOfType(InvalidFeedbackException.class)
                .isThrownBy(() -> feedback.submitSurvey(REQUEST, new SurveyAnswersDto(4, 5, -1, Optional.empty())))
                .satisfies(failure -> assertThat(failure.field()).isEqualTo("information"));

        assertThat(surveys.findAll()).isEmpty();
    }

    @Test
    @DisplayName("E1: a comment longer than 1,000 characters is rejected")
    void rejectsATooLongComment() {
        when(requests.findOwnership(REQUEST)).thenReturn(Optional.of(ownership(REQUEST, PATIENT,
                RequestStatus.PERFORMED)));
        String tooLong = "x".repeat(IFeedbackService.MAX_COMMENT_LENGTH + 1);

        assertThatExceptionOfType(InvalidFeedbackException.class)
                .isThrownBy(() -> feedback.submitSurvey(REQUEST, new SurveyAnswersDto(4, 5, 3, Optional.of(tooLong))))
                .satisfies(failure -> assertThat(failure.field()).isEqualTo("comment"));

        assertThat(surveys.findAll()).isEmpty();
    }

    @Test
    @DisplayName("E3: a user without the patient role is denied")
    void rejectsACallerWithoutThePatientRole() {
        signInAs(PHYSICIAN, Role.PHYSICIAN);

        assertThatThrownBy(() -> feedback.submitIncident(new NewIncidentDto("The room was dirty", Optional.empty())))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> feedback.getMyIncidents()).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> feedback.getTestsAwaitingSurvey()).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> feedback.submitSurvey(REQUEST, new SurveyAnswersDto(4, 5, 3, Optional.empty())))
                .isInstanceOf(AccessDeniedException.class);
    }

    private static Throwable catchFailure(Runnable action) {
        return org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class, action::run);
    }

    private void signInAs(String userId, Role role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(userId, "n/a",
                AuthorityUtils.createAuthorityList(role.authority())));
    }

    private static RequestDto request(long id, RequestStatus status, Instant createdAt) {
        return new RequestDto(id, PATIENT, "RX", "Fictitious indication", "Fictitious justification", "ROUTINE",
                status, PHYSICIAN, createdAt);
    }

    private static RequestOwnershipDto ownership(long id, String patientId, RequestStatus status) {
        return new RequestOwnershipDto(id, patientId, PHYSICIAN, status);
    }

    private static AppointmentOwnershipDto ownership(long id, String patientId) {
        return new AppointmentOwnershipDto(id, patientId, AppointmentStatus.BOOKED);
    }

    private static AppointmentDto appointment(long id, String patientId, AppointmentStatus status) {
        return new AppointmentDto(id, 1L, patientId, "RX",
                new SlotDto("R-1", LocalDateTime.of(2026, 12, 15, 9, 0), LocalDateTime.of(2026, 12, 15, 9, 30)),
                FeedbackTestApplication.NOW, status, Optional.empty());
    }
}
