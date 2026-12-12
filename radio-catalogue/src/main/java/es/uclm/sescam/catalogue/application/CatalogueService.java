package es.uclm.sescam.catalogue.application;

import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.catalogue.api.ClinicalGuideDto;
import es.uclm.sescam.catalogue.api.DuplicateTestTypeException;
import es.uclm.sescam.catalogue.api.ICatalogueService;
import es.uclm.sescam.catalogue.api.TestTypeData;
import es.uclm.sescam.catalogue.api.TestTypeDto;
import es.uclm.sescam.catalogue.domain.TestType;
import es.uclm.sescam.catalogue.infrastructure.TestTypeRepository;
import es.uclm.sescam.common.api.CurrentUser;
import es.uclm.sescam.common.api.NotFoundException;
import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.common.api.UserRef;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/**
 * Implementation of {@link ICatalogueService} (CU-23): the catalogue of test types, with logical
 * deactivation and an audit entry for every change (P-12).
 *
 * <p>Reading is open to every authenticated user; writing is restricted to administrators by
 * {@code @PreAuthorize} on the controller (D-09). The audit entry is recorded after the change is
 * saved, but {@link IAuditService#record} runs in its own transaction (CU-19), so the entry is kept
 * even if the change is later rolled back: in that rare case the log shows an attempted change that
 * was not stored, never a stored change that is missing from the log.
 */
@Service
public class CatalogueService implements ICatalogueService {

    /** Action recorded when a test type is created. */
    static final String CREATE_ACTION = "CREATE";

    /** Action recorded when the attributes of a test type change. */
    static final String UPDATE_ACTION = "UPDATE";

    /** Action recorded when a test type is deactivated. */
    static final String DEACTIVATE_ACTION = "DEACTIVATE";

    private static final String RESOURCE_PREFIX = "catalogue/";

    private final TestTypeRepository repository;
    private final IAuditService audit;

    /**
     * Creates the service.
     *
     * @param repository the store of test types
     * @param audit      the audit log where every change is recorded
     */
    public CatalogueService(TestTypeRepository repository, IAuditService audit) {
        this.repository = repository;
        this.audit = audit;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public Optional<TestTypeDto> findTestType(String code) {
        String normalized = TestType.normalize(code);
        if (normalized == null) {
            return Optional.empty();
        }
        return repository.findById(normalized).map(TestType::toDto);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public List<TestTypeDto> listActiveTestTypes() {
        return repository.findByActiveTrueOrderByName().stream().map(TestType::toDto).toList();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public boolean isRequestable(String code) {
        String normalized = TestType.normalize(code);
        if (normalized == null) {
            return false;
        }
        return repository.findById(normalized).map(TestType::isActive).orElse(false);
    }

    /**
     * {@inheritDoc}
     *
     * <p>Demo/seed clinical guides for CU-05. No real medical content is included.
     */
    @Override
    @Transactional(readOnly = true)
    public List<ClinicalGuideDto> getGuides(String testTypeCode) {
        String normalized = TestType.normalize(testTypeCode);
        if (normalized == null || repository.findById(normalized).isEmpty()) {
            return List.of();
        }
        return demoGuides(normalized);
    }

    private static List<ClinicalGuideDto> demoGuides(String code) {
        return switch (code) {
            case "RX-THORAX" -> List.of(
                    new ClinicalGuideDto(code, "Before the test (demo)",
                            "Demo guide: bring previous imaging if available. Remove metal objects from the chest area."),
                    new ClinicalGuideDto(code, "After the test (demo)",
                            "Demo guide: no special care is usually needed. Follow the physician's instructions."));
            case "ECO-ABD" -> List.of(
                    new ClinicalGuideDto(code, "Preparation (demo)",
                            "Demo guide: fasting may be requested depending on the indication. Drink water as instructed."));
            case "TAC-CRANEO" -> List.of(
                    new ClinicalGuideDto(code, "Before the test (demo)",
                            "Demo guide: inform staff about allergies or pregnancy. Stay still during the scan."));
            case "RM-RODILLA" -> List.of(
                    new ClinicalGuideDto(code, "Preparation (demo)",
                            "Demo guide: remove metal objects and inform staff about implants or devices."));
            default -> List.of(new ClinicalGuideDto(code, "General guide (demo)",
                    "Demo guide: follow the preparation instructions provided for this test type and ask staff if you have questions."));
        };
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public TestTypeDto create(String code, TestTypeData data) {
        String normalized = TestType.requireCode(code);
        UserRef user = currentUser();
        if (repository.findById(normalized).isPresent()) {
            throw new DuplicateTestTypeException(normalized);
        }
        TestType stored = repository.save(TestType.create(normalized, data));
        audit.record(user, CREATE_ACTION, RESOURCE_PREFIX + normalized);
        return stored.toDto();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional
    public TestTypeDto update(String code, TestTypeData data) {
        String normalized = TestType.requireCode(code);
        UserRef user = currentUser();
        TestType testType = requireTestType(normalized);
        testType.changeAttributes(data);
        TestType stored = repository.save(testType);
        audit.record(user, UPDATE_ACTION, RESOURCE_PREFIX + normalized);
        return stored.toDto();
    }

    /**
     * {@inheritDoc}
     *
     * <p>Deactivating an already deactivated test type records no second entry: nothing changed.
     */
    @Override
    @Transactional
    public void deactivate(String code) {
        String normalized = TestType.requireCode(code);
        UserRef user = currentUser();
        TestType testType = requireTestType(normalized);
        if (!testType.isActive()) {
            return;
        }
        testType.deactivate();
        repository.save(testType);
        audit.record(user, DEACTIVATE_ACTION, RESOURCE_PREFIX + normalized);
    }

    private TestType requireTestType(String code) {
        return repository.findById(code).orElseThrow(
                () -> new NotFoundException("No test type with code " + code));
    }

    /**
     * The administrator behind the request, for the audit entry. The controller has already checked
     * the role with {@code @PreAuthorize}; the reference is only what the log stores.
     *
     * @return the current user as an administrator
     */
    private UserRef currentUser() {
        String id = CurrentUser.requireUserId();
        return new UserRef(id, id, Role.ADMINISTRATOR);
    }
}
