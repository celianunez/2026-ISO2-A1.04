package es.uclm.sescam.patient.application;

import es.uclm.sescam.audit.api.AuditResult;
import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.common.api.CurrentUser;
import es.uclm.sescam.common.api.NotFoundException;
import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.common.api.UserRef;
import es.uclm.sescam.hceadapter.api.HcePatientDto;
import es.uclm.sescam.hceadapter.api.HceUnavailableException;
import es.uclm.sescam.hceadapter.api.IHceGateway;
import es.uclm.sescam.patient.api.DuplicatePatientException;
import es.uclm.sescam.patient.api.IPatientService;
import es.uclm.sescam.patient.api.InvalidPatientException;
import es.uclm.sescam.patient.api.LookupOutcome;
import es.uclm.sescam.patient.api.PatientDataDto;
import es.uclm.sescam.patient.api.PatientDto;
import es.uclm.sescam.patient.api.PatientLookupDto;
import es.uclm.sescam.patient.api.PatientSearchCriteria;
import es.uclm.sescam.patient.api.Sex;
import es.uclm.sescam.patient.domain.Patient;
import es.uclm.sescam.patient.infrastructure.PatientRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/** Implements the CU-12 patient record and its audit trail. */
@Service
@Transactional(readOnly = true)
public class PatientService implements IPatientService {

    private static final Pattern IDENTIFIER_SEGMENT = Pattern.compile("[A-Za-z0-9._~-]+");
    private static final String PATIENT_RESOURCE = "patient/";
    private static final int MAX_IDENTIFIER_LENGTH = IAuditService.MAX_RESOURCE_LENGTH - PATIENT_RESOURCE.length();
    private static final int MAX_TEXT_LENGTH = 255;

    private final PatientRepository patients;
    private final IHceGateway hce;
    private final IAuditService audit;
    private final Clock clock;

    @Autowired
    public PatientService(PatientRepository patients, IHceGateway hce, IAuditService audit,
            ObjectProvider<Clock> clocks) {
        this(patients, hce, audit, clocks.getIfUnique(() -> Clock.system(ZoneId.of("Europe/Madrid"))));
    }

    PatientService(PatientRepository patients, IHceGateway hce, IAuditService audit, Clock clock) {
        this.patients = patients;
        this.hce = hce;
        this.audit = audit;
        this.clock = clock;
    }

    @Override
    public PatientLookupDto lookUp(String identifier) {
        String id = validateIdentifier(identifier);
        Optional<PatientDto> local = findById(id);
        if (local.isPresent()) {
            return new PatientLookupDto(LookupOutcome.LOCAL_MATCH, local, Optional.empty());
        }

        Optional<HcePatientDto> external;
        try {
            external = hce.findPatient(id);
        } catch (HceUnavailableException unavailable) {
            audit.record(currentActor(), "HCE_LOOKUP", PATIENT_RESOURCE + id, AuditResult.FAILURE);
            return new PatientLookupDto(LookupOutcome.HCE_UNAVAILABLE, Optional.empty(), Optional.empty());
        }
        if (external.isEmpty()) {
            return new PatientLookupDto(LookupOutcome.NOT_FOUND, Optional.empty(), Optional.empty());
        }

        auditRead(id);
        HcePatientDto prefill = external.get();
        PatientDataDto data = new PatientDataDto(prefill.name(), prefill.birthDate(), fromHceSex(prefill.sex()),
                clean(prefill.address()), clean(prefill.phone()));
        return new PatientLookupDto(LookupOutcome.HCE_MATCH, Optional.empty(), Optional.of(data));
    }

    @Override
    @Transactional
    @PreAuthorize("hasRole('ADMISSIONS')")
    public PatientDto register(String identifier, PatientDataDto data) {
        String id = validateIdentifier(identifier);
        PatientDataDto validated = validateData(data);
        if (patients.existsById(id)) {
            throw new DuplicatePatientException(id);
        }
        Patient patient = new Patient(id, validated);
        try {
            patients.saveAndFlush(patient);
        } catch (DataIntegrityViolationException failure) {
            // The primary key also rejects a concurrent registration after the existence check.
            if (failure.getMostSpecificCause() instanceof SQLException sql && "23505".equals(sql.getSQLState())) {
                throw new DuplicatePatientException(id);
            }
            throw failure;
        }
        audit.recordInCurrentTransaction(currentActor(), "CREATE", PATIENT_RESOURCE + id);
        return patient.toDto();
    }

    @Override
    @Transactional
    @PreAuthorize("hasRole('ADMISSIONS')")
    public PatientDto update(String identifier, PatientDataDto data) {
        String id = validateIdentifier(identifier);
        Patient patient = requirePatient(id);
        patient.update(validateData(data));
        audit.recordInCurrentTransaction(currentActor(), "UPDATE", PATIENT_RESOURCE + id);
        return patient.toDto();
    }

    @Override
    @Transactional
    @PreAuthorize("hasRole('ADMISSIONS')")
    public void deactivate(String identifier) {
        String id = validateIdentifier(identifier);
        if (requirePatient(id).deactivate()) {
            audit.recordInCurrentTransaction(currentActor(), "DEACTIVATE", PATIENT_RESOURCE + id);
        }
    }

    @Override
    public Optional<PatientDto> findById(String identifier) {
        String id = validateIdentifier(identifier);
        Optional<PatientDto> patient = patients.findById(id).map(Patient::toDto);
        if (patient.isPresent()) {
            auditRead(id);
        }
        return patient;
    }

    @Override
    public List<PatientDto> search(PatientSearchCriteria criteria) {
        String text = clean(criteria.text()).toLowerCase(Locale.ROOT);
        List<PatientDto> matches = patients.search(text, criteria.includeInactive()).stream()
                .map(Patient::toDto)
                .toList();
        matches.forEach(patient -> auditRead(patient.identifier()));
        return matches;
    }

    private Patient requirePatient(String id) {
        return patients.findById(id).orElseThrow(() -> new NotFoundException("No patient with identifier " + id));
    }

    private void auditRead(String identifier) {
        audit.record(currentActor(), "READ", PATIENT_RESOURCE + identifier);
    }

    private static UserRef currentActor() {
        String id = CurrentUser.findUserId().orElse(null);
        if (id == null) {
            return null;
        }
        Set<Role> roles = CurrentUser.findRoles();
        Role role = roles.contains(Role.ADMISSIONS) ? Role.ADMISSIONS : roles.stream().findFirst().orElse(null);
        return new UserRef(id, id, role);
    }

    private static String validateIdentifier(String value) {
        String identifier = clean(value);
        if (identifier.isEmpty()) {
            throw new InvalidPatientException("identifier", "The patient identifier is required");
        }
        if (identifier.length() > MAX_IDENTIFIER_LENGTH) {
            throw new InvalidPatientException("identifier", "The patient identifier is too long");
        }
        if (!IDENTIFIER_SEGMENT.matcher(identifier).matches() || identifier.equals(".") || identifier.equals("..")) {
            throw new InvalidPatientException("identifier", "The patient identifier must be a single URL segment");
        }
        return identifier;
    }

    private PatientDataDto validateData(PatientDataDto data) {
        if (data == null) {
            throw new InvalidPatientException("name", "The patient name is required");
        }
        String name = checkedText("name", data.name());
        if (name.isEmpty()) {
            throw new InvalidPatientException("name", "The patient name is required");
        }
        if (data.birthDate() == null || data.birthDate().isAfter(LocalDate.now(clock))) {
            throw new InvalidPatientException("birthDate", "The birth date is required and cannot be in the future");
        }
        Sex sex = data.sex() == null ? Sex.UNKNOWN : data.sex();
        return new PatientDataDto(name, data.birthDate(), sex, checkedText("address", data.address()),
                checkedText("phone", data.phone()));
    }

    private static String checkedText(String field, String value) {
        String text = clean(value);
        if (text.length() > MAX_TEXT_LENGTH) {
            throw new InvalidPatientException(field, "The " + field + " is too long");
        }
        return text;
    }

    private static String clean(String value) {
        return value == null ? "" : value.strip();
    }

    private static Sex fromHceSex(String value) {
        return switch (clean(value).toLowerCase(Locale.ROOT)) {
            case "female" -> Sex.FEMALE;
            case "male" -> Sex.MALE;
            case "other" -> Sex.OTHER;
            default -> Sex.UNKNOWN;
        };
    }
}
