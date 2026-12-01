package es.uclm.sescam.patient.application;

import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.hceadapter.api.HcePatientDto;
import es.uclm.sescam.hceadapter.api.IHceGateway;
import es.uclm.sescam.patient.api.DuplicatePatientException;
import es.uclm.sescam.patient.api.InvalidPatientException;
import es.uclm.sescam.patient.api.LookupOutcome;
import es.uclm.sescam.patient.api.PatientDataDto;
import es.uclm.sescam.patient.api.PatientDto;
import es.uclm.sescam.patient.api.PatientLookupDto;
import es.uclm.sescam.patient.api.Sex;
import es.uclm.sescam.patient.domain.Patient;
import es.uclm.sescam.patient.infrastructure.PatientRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PatientServiceTest {

    private static final String ID = "DEMO-PATIENT-010";
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-01T10:00:00Z"),
            ZoneId.of("Europe/Madrid"));
    private static final LocalDate TODAY = LocalDate.now(CLOCK);
    private static final LocalDate BIRTH_DATE = LocalDate.of(1990, 2, 1);

    @Mock
    private PatientRepository repository;

    @Mock
    private IHceGateway hce;

    @Mock
    private IAuditService audit;

    @Test
    @DisplayName("T-03 rejects a birth date after today")
    void rejectsFutureBirthDate() {
        assertInvalid("birthDate", () -> service().register(ID, data("Demo Patient", TODAY.plusDays(1))));
    }

    @Test
    @DisplayName("T-04 accepts today's birth date")
    void acceptsTodayAsBirthDate() {
        assertThat(service().register(ID, data("Demo Patient", TODAY)).birthDate()).isEqualTo(TODAY);
    }

    @Test
    @DisplayName("T-06 accepts a 192-character identifier and rejects 193")
    void validatesIdentifierLength() {
        String longest = "X".repeat(192);
        assertThat(service().register(longest, data("Demo Patient", BIRTH_DATE)).identifier())
                .isEqualTo(longest);
        assertInvalid("identifier", () -> service().register(longest + "X", data("Demo Patient", BIRTH_DATE)));
    }

    @Test
    @DisplayName("T-07 accepts a 255-character name and rejects 256")
    void validatesNameLength() {
        String longest = "X".repeat(255);
        assertThat(service().register(ID, data(longest, BIRTH_DATE)).name()).isEqualTo(longest);
        assertInvalid("name", () -> service().register(ID, data(longest + "X", BIRTH_DATE)));
    }

    @Test
    @DisplayName("T-08 supplies defaults for optional patient fields")
    void fillsOptionalDefaults() {
        PatientDto patient = service().register(ID, new PatientDataDto("Demo Patient", BIRTH_DATE,
                null, null, null));
        assertThat(patient.sex()).isEqualTo(Sex.UNKNOWN);
        assertThat(patient.address()).isEmpty();
        assertThat(patient.phone()).isEmpty();
    }

    @ParameterizedTest(name = "T-13 SQLState {0}")
    @ValueSource(strings = {"23505", "23502"})
    void translatesOnlyDuplicateIntegrityViolations(String state) {
        DataIntegrityViolationException failure = new DataIntegrityViolationException("Fictitious constraint failure",
                new SQLException("Fictitious database error", state));
        when(repository.saveAndFlush(any(Patient.class))).thenThrow(failure);
        if ("23505".equals(state)) {
            assertThatThrownBy(() -> service().register(ID, data("Demo Patient", BIRTH_DATE)))
                    .isInstanceOf(DuplicatePatientException.class);
        } else {
            assertThatThrownBy(() -> service().register(ID, data("Demo Patient", BIRTH_DATE)))
                    .isSameAs(failure);
        }
        verifyNoInteractions(audit);
    }

    @ParameterizedTest(name = "{0} local lookup with active={1} never calls HCE")
    @CsvSource({"T-22,false", "T-30,true"})
    void localLookupDoesNotDependOnHce(String caseId, boolean active) {
        Patient local = new Patient(ID, data("Demo Patient", BIRTH_DATE));
        if (!active) {
            local.deactivate();
        }
        when(repository.findById(ID)).thenReturn(Optional.of(local));

        PatientLookupDto result = service().lookUp(ID);

        assertThat(result.outcome()).isEqualTo(LookupOutcome.LOCAL_MATCH);
        assertThat(result.patient()).contains(local.toDto());
        assertThat(result.patient().orElseThrow().active()).isEqualTo(active);
        verifyNoInteractions(hce);
    }

    @ParameterizedTest(name = "T-31 HCE sex ''{0}'' maps to {1}")
    @CsvSource({"female,FEMALE", "male,MALE", "other,OTHER", "unknown,UNKNOWN", "'',UNKNOWN", "FEMALE,FEMALE"})
    void mapsHceSex(String value, Sex expected) {
        when(hce.findPatient(ID)).thenReturn(Optional.of(new HcePatientDto(ID, "Demo Patient", BIRTH_DATE,
                value, "", "")));

        PatientLookupDto result = service().lookUp(ID);

        assertThat(result.outcome()).isEqualTo(LookupOutcome.HCE_MATCH);
        assertThat(result.prefill().orElseThrow().sex()).isEqualTo(expected);
    }

    private PatientService service() {
        return new PatientService(repository, hce, audit, CLOCK);
    }

    private static PatientDataDto data(String name, LocalDate birthDate) {
        return new PatientDataDto(name, birthDate, Sex.UNKNOWN, "", "");
    }

    private static void assertInvalid(String field, Runnable operation) {
        assertThatThrownBy(operation::run).isInstanceOfSatisfying(InvalidPatientException.class,
                failure -> assertThat(failure.field()).isEqualTo(field));
    }
}
