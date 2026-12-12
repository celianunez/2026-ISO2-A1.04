package es.uclm.sescam.request;

import es.uclm.sescam.audit.api.AuditEntryDto;
import es.uclm.sescam.audit.api.AuditResult;
import es.uclm.sescam.catalogue.api.Modality;
import es.uclm.sescam.catalogue.api.TestTypeDto;
import es.uclm.sescam.common.api.ForbiddenOperationException;
import es.uclm.sescam.common.api.NotFoundException;
import es.uclm.sescam.request.api.FollowUpChangeDto;
import es.uclm.sescam.request.api.FollowUpSeriesDto;
import es.uclm.sescam.request.api.InvalidRequestException;
import es.uclm.sescam.request.api.NewFollowUpSeriesDto;
import es.uclm.sescam.request.api.PlannedFollowUpDto;
import es.uclm.sescam.request.api.RequestStatus;
import es.uclm.sescam.request.api.SeriesStatus;
import es.uclm.sescam.request.domain.DiagnosticRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;

/** CU-07-S (#197): the follow-up series and the requests created on their dates (D-51). */
class FollowUpSeriesTest extends RequestTestSupport {

    /** Today in the test clock (2026-12-02 09:00 UTC, Madrid). */
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);
    private static final String NOT_SUITABLE = "RX-HAND";

    @BeforeEach
    void suitableTestTypes() {
        when(catalogue.findTestType(TEST_TYPE)).thenReturn(Optional.of(testType(TEST_TYPE, true)));
        when(catalogue.isRequestable(NOT_SUITABLE)).thenReturn(true);
        when(catalogue.findTestType(NOT_SUITABLE)).thenReturn(Optional.of(testType(NOT_SUITABLE, false)));
    }

    @Test
    @DisplayName("1 every 3 months, 4 times from today: 4 planned dates and the first request created at once")
    void ordersASeriesAndCreatesTheRequestOfToday() {
        authenticate(PHYSICIAN, "PHYSICIAN");

        FollowUpSeriesDto series = service.createFollowUpSeries(order(Period.ofMonths(3), TODAY, 4, null));

        assertThat(series.status()).isEqualTo(SeriesStatus.ACTIVE);
        assertThat(series.physicianId()).isEqualTo(PHYSICIAN);
        assertThat(series.repetitions()).contains(4);
        assertThat(series.endDate()).isEmpty();
        assertThat(series.plannedDates()).extracting(PlannedFollowUpDto::date).containsExactly(TODAY,
                LocalDate.of(2027, 3, 2), LocalDate.of(2027, 6, 2), LocalDate.of(2027, 9, 2));
        long requestId = series.plannedDates().get(0).requestId().orElseThrow();
        assertThat(series.plannedDates().subList(1, 4)).allSatisfy(date -> assertThat(date.requestId()).isEmpty());
        DiagnosticRequest request = requests.findById(requestId).orElseThrow();
        assertThat(request.getStatus()).isEqualTo(RequestStatus.PENDING_APPOINTMENT);
        assertThat(request.toDto().physicianId()).isEqualTo(PHYSICIAN);
        assertThat(request.getPriority()).isEqualTo("ROUTINE");
        assertThat(actions(PATIENT)).contains("CREATE_SERIES", "CREATE");
    }

    @Test
    @DisplayName("2 weekly until an end date from a later day: 5 planned dates and no request yet")
    void ordersASeriesWithAnEndDate() {
        authenticate(PHYSICIAN, "PHYSICIAN");

        FollowUpSeriesDto series = service.createFollowUpSeries(order(Period.ofWeeks(1), LocalDate.of(2026, 12, 10),
                null, LocalDate.of(2027, 1, 7)));

        assertThat(series.plannedDates()).extracting(PlannedFollowUpDto::date).hasSize(5)
                .startsWith(LocalDate.of(2026, 12, 10)).endsWith(LocalDate.of(2027, 1, 7));
        assertThat(series.endDate()).contains(LocalDate.of(2027, 1, 7));
        assertThat(requests.findAll()).isEmpty();
    }

    @Test
    @DisplayName("3 the timer creates each request on its date, once, without a session, and finishes the series")
    void theTimerCreatesEachRequestOnceAndFinishesTheSeries() {
        authenticate(PHYSICIAN, "PHYSICIAN");
        long seriesId = service.createFollowUpSeries(order(Period.ofMonths(3), TODAY, 4, null)).id();
        SecurityContextHolder.clearContext();

        moveTo(LocalDate.of(2027, 3, 2));
        assertThat(service.generateDueFollowUps()).isEqualTo(1);
        assertThat(service.generateDueFollowUps()).isZero();
        moveTo(LocalDate.of(2027, 9, 2));
        assertThat(service.generateDueFollowUps()).isEqualTo(2);

        assertThat(requests.findAll()).hasSize(4)
                .allSatisfy(request -> assertThat(request.toDto().physicianId()).isEqualTo(PHYSICIAN));
        assertThat(entriesOf(PATIENT)).filteredOn(entry -> entry.action().equals("CREATE")
                && entry.userId().equals("system")).hasSize(3);
        authenticate(PHYSICIAN, "PHYSICIAN");
        FollowUpSeriesDto series = service.findMySeries().get(0);
        assertThat(series.id()).isEqualTo(seriesId);
        assertThat(series.status()).isEqualTo(SeriesStatus.FINISHED);
        assertThat(series.plannedDates()).allSatisfy(date -> assertThat(date.requestId()).isPresent());
    }

    @Test
    @DisplayName("4 a run after missed days creates every date that has come, in order")
    void aLateRunCreatesEveryDueDate() {
        authenticate(PHYSICIAN, "PHYSICIAN");
        service.createFollowUpSeries(order(Period.ofWeeks(1), LocalDate.of(2026, 12, 10), 5, null));
        SecurityContextHolder.clearContext();

        moveTo(LocalDate.of(2026, 12, 24));

        assertThat(service.generateDueFollowUps()).isEqualTo(3);
        assertThat(service.generateDueFollowUps()).isZero();
    }

    @Test
    @DisplayName("E5 a failure in one series does not stop the others, and the next run creates it without duplicates")
    void aFailingSeriesIsRetriedOnTheNextRun() {
        authenticate(PHYSICIAN, "PHYSICIAN");
        service.createFollowUpSeries(order(Period.ofWeeks(1), LocalDate.of(2026, 12, 9), 2, null));
        service.createFollowUpSeries(new NewFollowUpSeriesDto(OTHER_PATIENT, TEST_TYPE, "Indication", "Justification",
                "ROUTINE", Period.ofWeeks(1), LocalDate.of(2026, 12, 9), 2, null));
        SecurityContextHolder.clearContext();
        moveTo(LocalDate.of(2026, 12, 9));
        when(patients.findById(OTHER_PATIENT)).thenThrow(new IllegalStateException("HCE unavailable"));

        assertThat(service.generateDueFollowUps()).isEqualTo(1);
        assertThat(requests.findAll()).extracting(DiagnosticRequest::getPatientId).containsExactly(PATIENT);

        doReturn(Optional.of(patient(OTHER_PATIENT, true))).when(patients).findById(OTHER_PATIENT);
        assertThat(service.generateDueFollowUps()).isEqualTo(1);
        assertThat(requests.findAll()).extracting(DiagnosticRequest::getPatientId)
                .containsExactlyInAnyOrder(PATIENT, OTHER_PATIENT);
    }

    @Test
    @DisplayName("A1 a suspended series generates nothing, keeps its requests, and suspending again changes nothing")
    void suspendsASeries() {
        authenticate(PHYSICIAN, "PHYSICIAN");
        long seriesId = service.createFollowUpSeries(order(Period.ofMonths(1), TODAY, 3, null)).id();

        FollowUpSeriesDto suspended = service.suspendSeries(seriesId);
        assertThat(suspended.status()).isEqualTo(SeriesStatus.SUSPENDED);
        assertThat(suspended.plannedDates()).singleElement()
                .satisfies(date -> assertThat(date.requestId()).isPresent());
        assertThat(service.suspendSeries(seriesId).status()).isEqualTo(SeriesStatus.SUSPENDED);
        assertThat(actions(PATIENT)).containsOnlyOnce("SUSPEND_SERIES");

        moveTo(LocalDate.of(2027, 3, 2));
        assertThat(service.generateDueFollowUps()).isZero();
        assertThat(requests.findAll()).hasSize(1);
        assertThatThrownBy(() -> service.modifySeries(seriesId, new FollowUpChangeDto(Period.ofMonths(2), 3, null)))
                .isInstanceOfSatisfying(InvalidRequestException.class, e -> assertThat(e.field()).isEqualTo("status"));
    }

    @Test
    @DisplayName("A1 a finished series cannot be suspended")
    void aFinishedSeriesCannotBeSuspended() {
        authenticate(PHYSICIAN, "PHYSICIAN");
        FollowUpSeriesDto once = service.createFollowUpSeries(order(Period.ofMonths(1), TODAY, 1, null));
        assertThat(once.status()).isEqualTo(SeriesStatus.FINISHED);

        assertThatThrownBy(() -> service.suspendSeries(once.id()))
                .isInstanceOfSatisfying(InvalidRequestException.class, e -> assertThat(e.field()).isEqualTo("status"));
    }

    @Test
    @DisplayName("A2 modifying recalculates the dates to come from the last generated one and keeps the generated")
    void modifiesTheRecurrence() {
        authenticate(PHYSICIAN, "PHYSICIAN");
        FollowUpSeriesDto created = service.createFollowUpSeries(order(Period.ofMonths(3), TODAY, 4, null));
        long firstRequest = created.plannedDates().get(0).requestId().orElseThrow();

        FollowUpSeriesDto changed = service.modifySeries(created.id(), new FollowUpChangeDto(Period.ofMonths(1), 3,
                null));

        assertThat(changed.interval()).isEqualTo(Period.ofMonths(1));
        assertThat(changed.plannedDates()).extracting(PlannedFollowUpDto::date)
                .containsExactly(TODAY, LocalDate.of(2027, 1, 2), LocalDate.of(2027, 2, 2));
        assertThat(changed.plannedDates().get(0).requestId()).contains(firstRequest);
        assertThat(actions(PATIENT)).contains("MODIFY_SERIES");
        assertThatThrownBy(() -> service.modifySeries(created.id(), new FollowUpChangeDto(Period.ofMonths(1), 0,
                null))).isInstanceOfSatisfying(InvalidRequestException.class,
                        e -> assertThat(e.field()).isEqualTo("repetitions"));
    }

    @Test
    @DisplayName("A2/D-60 a change that makes a date due is rejected for an inactive patient and nothing changes")
    void aChangeDoesNotCreateRequestsForAnInactivePatient() {
        authenticate(PHYSICIAN, "PHYSICIAN");
        long seriesId = service.createFollowUpSeries(order(Period.ofMonths(3), TODAY, 4, null)).id();
        moveTo(LocalDate.of(2027, 1, 10));
        doReturn(Optional.of(patient(PATIENT, false))).when(patients).findById(PATIENT);

        assertThatThrownBy(() -> service.modifySeries(seriesId, new FollowUpChangeDto(Period.ofMonths(1), 4, null)))
                .isInstanceOfSatisfying(InvalidRequestException.class, e -> assertThat(e.field()).isEqualTo("patientId"));

        assertThat(requests.findAll()).hasSize(1);
        FollowUpSeriesDto unchanged = service.findMySeries().get(0);
        assertThat(unchanged.interval()).isEqualTo(Period.ofMonths(3));
        assertThat(actions(PATIENT)).doesNotContain("MODIFY_SERIES");
        // A change that makes no date due does not need the patient: nothing is created.
        assertThat(service.modifySeries(seriesId, new FollowUpChangeDto(Period.ofMonths(6), 3, null)).interval())
                .isEqualTo(Period.ofMonths(6));
        assertThat(requests.findAll()).hasSize(1);
    }

    @Test
    @DisplayName("D-60 the timer skips an inactive patient and creates the request once the patient is active again")
    void theTimerSkipsAnInactivePatient() {
        authenticate(PHYSICIAN, "PHYSICIAN");
        service.createFollowUpSeries(order(Period.ofWeeks(1), LocalDate.of(2026, 12, 9), 2, null));
        SecurityContextHolder.clearContext();
        moveTo(LocalDate.of(2026, 12, 9));
        doReturn(Optional.of(patient(PATIENT, false))).when(patients).findById(PATIENT);

        assertThat(service.generateDueFollowUps()).isZero();
        assertThat(requests.findAll()).isEmpty();

        doReturn(Optional.of(patient(PATIENT, true))).when(patients).findById(PATIENT);
        assertThat(service.generateDueFollowUps()).isEqualTo(1);
    }

    @Test
    @DisplayName("A2 a finished series becomes active again when the new recurrence gives it dates to come")
    void aFinishedSeriesIsReactivated() {
        authenticate(PHYSICIAN, "PHYSICIAN");
        FollowUpSeriesDto once = service.createFollowUpSeries(order(Period.ofMonths(3), TODAY, 1, null));

        FollowUpSeriesDto changed = service.modifySeries(once.id(), new FollowUpChangeDto(Period.ofMonths(3), 2, null));

        assertThat(changed.status()).isEqualTo(SeriesStatus.ACTIVE);
        assertThat(changed.plannedDates()).extracting(PlannedFollowUpDto::date)
                .containsExactly(TODAY, LocalDate.of(2027, 3, 2));
    }

    @ParameterizedTest(name = "E1/E2 {0} is rejected on the field {1} and nothing is stored")
    @MethodSource("invalidOrders")
    void rejectsAnInvalidOrder(String description, String field, NewFollowUpSeriesDto order) {
        authenticate(PHYSICIAN, "PHYSICIAN");

        assertThatThrownBy(() -> service.createFollowUpSeries(order))
                .isInstanceOfSatisfying(InvalidRequestException.class, e -> assertThat(e.field()).isEqualTo(field));
        assertThat(service.findMySeries()).isEmpty();
        assertThat(requests.findAll()).isEmpty();
    }

    static Stream<Arguments> invalidOrders() {
        LocalDate later = TODAY.plusDays(7);
        return Stream.of(
                Arguments.of("no interval", "interval", order(null, later, 2, null)),
                Arguments.of("a zero interval", "interval", order(Period.ZERO, later, 2, null)),
                Arguments.of("a negative interval", "interval", order(Period.ofDays(-7), later, 2, null)),
                Arguments.of("a first date in the past", "firstDate", order(Period.ofWeeks(1), TODAY.minusDays(1), 2,
                        null)),
                Arguments.of("both repetitions and end date", "repetitions", order(Period.ofWeeks(1), later, 2,
                        later.plusWeeks(2))),
                Arguments.of("neither repetitions nor end date", "repetitions", order(Period.ofWeeks(1), later, null,
                        null)),
                Arguments.of("zero repetitions", "repetitions", order(Period.ofWeeks(1), later, 0, null)),
                Arguments.of("an end date before the first date", "endDate", order(Period.ofWeeks(1), later, null,
                        later.minusDays(1))),
                Arguments.of("more than 52 repetitions", "repetitions", order(Period.ofWeeks(1), later, 53, null)),
                Arguments.of("an end date beyond 52 dates", "endDate", order(Period.ofWeeks(1), later, null,
                        later.plusWeeks(52))),
                Arguments.of("an unknown priority", "priority", new NewFollowUpSeriesDto(PATIENT, TEST_TYPE,
                        "Indication", "Justification", "SOON", Period.ofWeeks(1), later, 2, null)),
                Arguments.of("a test type not suitable for follow-up", "testTypeCode", new NewFollowUpSeriesDto(
                        PATIENT, NOT_SUITABLE, "Indication", "Justification", "ROUTINE", Period.ofWeeks(1), later, 2,
                        null)),
                Arguments.of("a test type that cannot be requested", "testTypeCode", new NewFollowUpSeriesDto(
                        PATIENT, "RX-UNKNOWN", "Indication", "Justification", "ROUTINE", Period.ofWeeks(1), later, 2,
                        null)),
                Arguments.of("no clinical indication", "clinicalIndication", new NewFollowUpSeriesDto(PATIENT,
                        TEST_TYPE, " ", "Justification", "ROUTINE", Period.ofWeeks(1), later, 2, null)),
                Arguments.of("an inactive patient", "patientId", new NewFollowUpSeriesDto(INACTIVE_PATIENT,
                        TEST_TYPE, "Indication", "Justification", "ROUTINE", Period.ofWeeks(1), later, 2, null)));
    }

    @Test
    @DisplayName("E3 an unknown patient or series is NotFoundException")
    void unknownPatientOrSeries() {
        authenticate(PHYSICIAN, "PHYSICIAN");

        assertThatThrownBy(() -> service.createFollowUpSeries(new NewFollowUpSeriesDto(UNKNOWN_PATIENT, TEST_TYPE,
                "Indication", "Justification", "ROUTINE", Period.ofWeeks(1), TODAY, 2, null)))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.suspendSeries(9_999L)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.modifySeries(9_999L, new FollowUpChangeDto(Period.ofWeeks(1), 2, null)))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("E3 another physician cannot change a series, the denial is audited, and only sees their own")
    void anotherPhysicianIsForbidden() {
        authenticate(PHYSICIAN, "PHYSICIAN");
        long seriesId = service.createFollowUpSeries(order(Period.ofMonths(1), TODAY, 3, null)).id();
        authenticate(OTHER_PHYSICIAN, "PHYSICIAN");

        assertThatThrownBy(() -> service.suspendSeries(seriesId)).isInstanceOf(ForbiddenOperationException.class);
        assertThatThrownBy(() -> service.modifySeries(seriesId, new FollowUpChangeDto(Period.ofWeeks(1), 3, null)))
                .isInstanceOf(ForbiddenOperationException.class);
        assertThat(service.findMySeries()).isEmpty();
        assertThat(entriesOf(PATIENT)).filteredOn(entry -> entry.result() == AuditResult.FAILURE)
                .extracting(AuditEntryDto::action).containsExactlyInAnyOrder("SUSPEND_SERIES", "MODIFY_SERIES");
        authenticate(PHYSICIAN, "PHYSICIAN");
        assertThat(service.findMySeries()).singleElement()
                .satisfies(series -> assertThat(series.status()).isEqualTo(SeriesStatus.ACTIVE));
    }

    @Test
    @DisplayName("A3 the physician lists their series, newest first, each read audited")
    void listsTheSeriesOfThePhysicianNewestFirst() {
        authenticate(PHYSICIAN, "PHYSICIAN");
        long older = service.createFollowUpSeries(order(Period.ofMonths(1), TODAY.plusDays(1), 2, null)).id();
        clock.set(NOW.plusSeconds(60));
        long newer = service.createFollowUpSeries(order(Period.ofMonths(2), TODAY.plusDays(1), 2, null)).id();

        assertThat(service.findMySeries()).extracting(FollowUpSeriesDto::id).containsExactly(newer, older);
        assertThat(actions(PATIENT)).filteredOn("READ"::equals).hasSize(2);
    }

    @ParameterizedTest(name = "E4 a user with role {0} cannot order, list, modify or suspend series")
    @ValueSource(strings = {"PATIENT", "ADMISSIONS", "ADMINISTRATOR"})
    void onlyPhysiciansManageSeries(String role) {
        authenticate("someone", role);

        assertThatThrownBy(() -> service.createFollowUpSeries(order(Period.ofMonths(1), TODAY, 2, null)))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.findMySeries()).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.modifySeries(1L, new FollowUpChangeDto(Period.ofMonths(1), 2, null)))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.suspendSeries(1L)).isInstanceOf(AccessDeniedException.class);
        assertThat(requests.findAll()).isEmpty();
    }

    private static NewFollowUpSeriesDto order(Period interval, LocalDate firstDate, Integer repetitions,
            LocalDate endDate) {
        return new NewFollowUpSeriesDto(PATIENT, TEST_TYPE, "Nodule follow-up", "Check the size of the nodule",
                "routine", interval, firstDate, repetitions, endDate);
    }

    private static TestTypeDto testType(String code, boolean suitableForFollowUp) {
        return new TestTypeDto(code, code, Modality.values()[0], "R1", 15, "", false, false, "", suitableForFollowUp,
                true);
    }

    private void moveTo(LocalDate day) {
        clock.set(day.atTime(7, 0).atZone(ZoneId.of("Europe/Madrid")).toInstant());
    }

    private List<String> actions(String patientId) {
        return entriesOf(patientId).stream().map(AuditEntryDto::action).toList();
    }
}
