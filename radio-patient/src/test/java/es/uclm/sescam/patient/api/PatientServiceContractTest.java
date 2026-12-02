package es.uclm.sescam.patient.api;

import es.uclm.sescam.audit.api.AuditEntryDto;
import es.uclm.sescam.audit.api.AuditQuery;
import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.common.api.NotFoundException;
import es.uclm.sescam.patient.PatientTestApplication;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Contract test of {@link IPatientService} (O4 of the quality gates, B1 of the Alpha 1 gate). Every check uses only
 * the {@code api} packages and follows the Javadoc of the interface, so it describes what the other modules (CU-06,
 * CU-13) and the client can rely on. It runs against the real service, the audit log and the HCE simulator on H2.
 */
@SpringBootTest(classes = PatientTestApplication.class,
        properties = {"spring.jpa.hibernate.ddl-auto=create-drop", "spring.jpa.open-in-view=false"})
class PatientServiceContractTest {

    // HCE_UNAVAILABLE, the fourth outcome of lookUp, needs another simulator mode: PatientServiceHceDownContractTest.

    static final String ADMISSIONS = "admissions01";
    private static final String PHYSICIAN = "physician01";
    private static final String LOCAL = "DEMO-PATIENT-020";
    static final String IN_HCE = "DEMO-PATIENT-001";
    private static final String UNKNOWN = "DEMO-UNKNOWN-999";
    static final LocalDate BIRTH_DATE = LocalDate.of(1990, 2, 1);
    static final PatientDataDto DATA =
            new PatientDataDto("Demo Patient Twenty", BIRTH_DATE, Sex.FEMALE, "20 Example Street", "600000020");

    @Autowired
    IPatientService service;

    @Autowired
    IAuditService audit;

    @Autowired
    JdbcTemplate database;

    @BeforeEach
    void cleanFixtures() {
        database.update("delete from audit_entry");
        database.update("delete from patients");
        authenticate(ADMISSIONS, "ADMISSIONS");
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    static void authenticate(String actor, String role) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(actor, "", AuthorityUtils.createAuthorityList("ROLE_" + role)));
    }

    private List<String> actionsOn(String identifier) {
        return audit.query(new AuditQuery(null, null, null, null, null, identifier)).stream()
                .map(AuditEntryDto::action).toList();
    }

    private static PatientDataDto named(String name) {
        return new PatientDataDto(name, BIRTH_DATE, Sex.UNKNOWN, "", "");
    }

    @Test
    @DisplayName("register: returns an active patient with the confirmed data, audited as CREATE")
    void registerReturnsAnActivePatient() {
        PatientDto registered = service.register(LOCAL, DATA);

        assertThat(registered).isEqualTo(new PatientDto(LOCAL, DATA.name(), BIRTH_DATE, Sex.FEMALE,
                DATA.address(), DATA.phone(), true));
        assertThat(service.findById(LOCAL)).contains(registered);
        assertThat(actionsOn(LOCAL)).contains("CREATE");
    }

    @Test
    @DisplayName("register: DuplicatePatientException for an existing identifier, active or not")
    void registerRejectsADuplicate() {
        service.register(LOCAL, DATA);
        assertThatThrownBy(() -> service.register(LOCAL, named("Another Name")))
                .isInstanceOf(DuplicatePatientException.class);

        service.deactivate(LOCAL);
        assertThatThrownBy(() -> service.register(LOCAL, named("Another Name")))
                .isInstanceOf(DuplicatePatientException.class);
        assertThat(service.findById(LOCAL)).map(PatientDto::name).contains(DATA.name());
    }

    @Test
    @DisplayName("register: InvalidPatientException names the missing or wrong field")
    void registerRejectsInvalidData() {
        assertThatThrownBy(() -> service.register(" ", DATA))
                .isInstanceOfSatisfying(InvalidPatientException.class, e -> assertThat(e.field()).isEqualTo("identifier"));
        assertThatThrownBy(() -> service.register(LOCAL, named(" ")))
                .isInstanceOfSatisfying(InvalidPatientException.class, e -> assertThat(e.field()).isEqualTo("name"));
        assertThatThrownBy(() -> service.register(LOCAL,
                new PatientDataDto("Demo", LocalDate.now().plusYears(1), Sex.UNKNOWN, "", "")))
                .isInstanceOfSatisfying(InvalidPatientException.class, e -> assertThat(e.field()).isEqualTo("birthDate"));
        assertThat(service.findById(LOCAL)).isEmpty();
    }

    @Test
    @DisplayName("register, update, deactivate: only admissions staff")
    void changesAreOnlyForAdmissions() {
        service.register(LOCAL, DATA);
        authenticate(PHYSICIAN, "PHYSICIAN");

        assertThatThrownBy(() -> service.register("DEMO-PATIENT-021", DATA)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.update(LOCAL, named("Changed"))).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.deactivate(LOCAL)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("update: changes the data, keeps the identifier and the active flag, audited as UPDATE")
    void updateChangesOnlyTheData() {
        service.register(LOCAL, DATA);
        PatientDataDto changed = new PatientDataDto("Demo Corrected Name", BIRTH_DATE, Sex.OTHER, "", "600000099");

        PatientDto updated = service.update(LOCAL, changed);

        assertThat(updated).isEqualTo(new PatientDto(LOCAL, changed.name(), BIRTH_DATE, Sex.OTHER, "", "600000099",
                true));
        assertThat(service.findById(LOCAL)).contains(updated);
        assertThat(actionsOn(LOCAL)).contains("UPDATE");
    }

    @Test
    @DisplayName("update: NotFoundException for an unknown patient, InvalidPatientException for wrong data")
    void updateRejectsAnUnknownPatientOrInvalidData() {
        service.register(LOCAL, DATA);

        assertThatThrownBy(() -> service.update(UNKNOWN, DATA)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.update(LOCAL, named("")))
                .isInstanceOfSatisfying(InvalidPatientException.class, e -> assertThat(e.field()).isEqualTo("name"));
        assertThat(service.findById(LOCAL)).map(PatientDto::name).contains(DATA.name());
    }

    @Test
    @DisplayName("deactivate: logical, idempotent, audited once; NotFoundException for an unknown patient")
    void deactivateIsLogicalAndIdempotent() {
        service.register(LOCAL, DATA);

        service.deactivate(LOCAL);
        service.deactivate(LOCAL);

        assertThat(service.findById(LOCAL)).map(PatientDto::active).contains(false);
        assertThat(actionsOn(LOCAL)).filteredOn("DEACTIVATE"::equals).hasSize(1);
        assertThatThrownBy(() -> service.deactivate(UNKNOWN)).isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("findById: the patient active or not, empty if unknown; usable by other roles; reads audited")
    void findByIdReturnsActiveAndInactivePatients() {
        service.register(LOCAL, DATA);
        service.deactivate(LOCAL);
        authenticate(PHYSICIAN, "PHYSICIAN");   // CU-06 checks the patient as a physician.

        assertThat(service.findById(LOCAL)).map(PatientDto::active).contains(false);
        assertThat(service.findById(UNKNOWN)).isEmpty();
        assertThat(audit.query(new AuditQuery(PHYSICIAN, null, null, null, "READ", LOCAL))).isNotEmpty();
    }

    @Test
    @DisplayName("search: ordered by name, by start of identifier or part of name ignoring case, inactive on demand")
    void searchFiltersAndOrders() {
        service.register("DEMO-PATIENT-031", named("Zoe Example"));
        service.register("DEMO-PATIENT-032", named("Adam Example"));
        service.register("OTHER-PATIENT-033", named("Maria Sample"));
        service.deactivate("DEMO-PATIENT-031");

        assertThat(service.search(new PatientSearchCriteria(null, false))).extracting(PatientDto::name)
                .containsExactly("Adam Example", "Maria Sample");
        assertThat(service.search(new PatientSearchCriteria(" ", true))).extracting(PatientDto::name)
                .containsExactly("Adam Example", "Maria Sample", "Zoe Example");
        assertThat(service.search(new PatientSearchCriteria("demo-patient", true))).extracting(PatientDto::identifier)
                .containsExactly("DEMO-PATIENT-032", "DEMO-PATIENT-031");
        assertThat(service.search(new PatientSearchCriteria("EXAMPLE", false))).extracting(PatientDto::identifier)
                .containsExactly("DEMO-PATIENT-032");
        assertThat(service.search(new PatientSearchCriteria("nobody", true))).isEmpty();
    }

    @Test
    @DisplayName("lookUp: LOCAL_MATCH first, with the stored patient active or not and no prefill")
    void lookUpPrefersTheLocalRecord() {
        service.register(IN_HCE, named("Local Copy"));
        service.deactivate(IN_HCE);

        PatientLookupDto found = service.lookUp(IN_HCE);

        assertThat(found.outcome()).isEqualTo(LookupOutcome.LOCAL_MATCH);
        assertThat(found.patient()).map(PatientDto::name).contains("Local Copy");
        assertThat(found.patient()).map(PatientDto::active).contains(false);
        assertThat(found.prefill()).isEmpty();
    }

    @Test
    @DisplayName("lookUp: HCE_MATCH with the HCE data to prefill, nothing stored; NOT_FOUND if neither has it")
    void lookUpFallsBackToHce() {
        PatientLookupDto fromHce = service.lookUp(IN_HCE);

        assertThat(fromHce.outcome()).isEqualTo(LookupOutcome.HCE_MATCH);
        assertThat(fromHce.patient()).isEmpty();
        assertThat(fromHce.prefill()).hasValueSatisfying(prefill -> {
            assertThat(prefill.name()).isEqualTo("Demo Patient One");
            assertThat(prefill.birthDate()).isEqualTo(LocalDate.of(1980, 1, 1));
            assertThat(prefill.sex()).isEqualTo(Sex.FEMALE);
        });
        assertThat(service.findById(IN_HCE)).isEmpty();

        PatientLookupDto missing = service.lookUp(UNKNOWN);
        assertThat(missing.outcome()).isEqualTo(LookupOutcome.NOT_FOUND);
        assertThat(missing.patient()).isEmpty();
        assertThat(missing.prefill()).isEmpty();
    }

    @Test
    @DisplayName("lookUp: InvalidPatientException for a blank identifier")
    void lookUpRejectsABlankIdentifier() {
        assertThatThrownBy(() -> service.lookUp(null))
                .isInstanceOfSatisfying(InvalidPatientException.class, e -> assertThat(e.field()).isEqualTo("identifier"));
    }
}
