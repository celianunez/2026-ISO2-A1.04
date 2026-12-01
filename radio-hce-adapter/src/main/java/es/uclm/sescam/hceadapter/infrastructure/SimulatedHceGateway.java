package es.uclm.sescam.hceadapter.infrastructure;

import es.uclm.sescam.hceadapter.api.HcePatientDto;
import es.uclm.sescam.hceadapter.api.HceStatusDto;
import es.uclm.sescam.hceadapter.api.HceUnavailableException;
import es.uclm.sescam.hceadapter.api.IHceGateway;
import es.uclm.sescam.hceadapter.api.IntegrationFailureDto;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Simulated HCE / admission system (D-08, CU-21): the only {@link IHceGateway} while {@code radio.adapters.mode} is
 * {@code simulator}.
 *
 * <p>It knows a small set of fictitious patients. With {@code radio.hce.simulator.down=true} every call to
 * {@link #findPatient(String)} fails as if HCE could not be reached. Failures are kept in memory so the integration
 * status page (CU-21-C) can show them; the adapter never writes to the audit log, the caller does (D-08).
 */
@Component
public class SimulatedHceGateway implements IHceGateway {

    static final int MAX_FAILURES = 20;

    static final String FIND_PATIENT_OPERATION = "findPatient";

    static final List<HcePatientDto> PATIENTS = List.of(
            new HcePatientDto("DEMO-PATIENT-001", "Demo Patient One", LocalDate.of(1980, 1, 1), "female",
                    "1 Example Street", "600000001"),
            new HcePatientDto("DEMO-PATIENT-002", "Demo Patient Two", LocalDate.of(1975, 5, 20), "male",
                    "2 Example Street", "600000002"),
            new HcePatientDto("DEMO-PATIENT-003", "Demo Patient Three", LocalDate.of(1992, 9, 12), "other",
                    "", ""));

    private final Map<String, HcePatientDto> patientsByIdentifier = new LinkedHashMap<>();
    private final Deque<IntegrationFailureDto> failures = new ArrayDeque<>();
    private final Object lock = new Object();
    private final boolean down;
    private volatile boolean lastCallFailed;

    /**
     * Creates the simulator.
     *
     * @param down {@code true} to simulate an HCE / admission system that cannot be reached (property
     *             {@code radio.hce.simulator.down})
     */
    public SimulatedHceGateway(@Value("${radio.hce.simulator.down:false}") boolean down) {
        this.down = down;
        this.lastCallFailed = false;
        PATIENTS.forEach(patient -> patientsByIdentifier.put(patient.identifier(), patient));
    }

    @Override
    public Optional<HcePatientDto> findPatient(String identifier) {
        if (down) {
            recordFailure(FIND_PATIENT_OPERATION, "The HCE / admission system cannot be reached (simulator in failure mode)");
            throw new HceUnavailableException("The HCE / admission system cannot be reached (simulator in failure mode)");
        }
        synchronized (lock) {
            lastCallFailed = false;
        }
        if (identifier == null || identifier.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(patientsByIdentifier.get(identifier));
    }

    @Override
    public HceStatusDto getStatus() {
        synchronized (lock) {
            return new HceStatusDto(!lastCallFailed, List.copyOf(failures));
        }
    }

    private void recordFailure(String operation, String message) {
        synchronized (lock) {
            lastCallFailed = true;
            failures.addFirst(new IntegrationFailureDto(Instant.now(), operation, message));
            while (failures.size() > MAX_FAILURES) {
                failures.removeLast();
            }
        }
    }
}
