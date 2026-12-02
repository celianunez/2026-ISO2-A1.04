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
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Simulated HCE / admission system (D-08, CU-21): the only {@link IHceGateway} in iteration 2.
 *
 * <p>It knows a small set of fictitious patients. The {@code radio.hce.simulator.mode} property injects an unavailable,
 * timeout or error response without waiting for real time. The legacy {@code radio.hce.simulator.down=true} property
 * remains an alias for {@code unavailable}. Failures are kept in memory so the integration status page (CU-21-C) can
 * show them; the adapter never writes to the audit log, the caller does (D-08).
 *
 * <p>This bean is registered unconditionally: a future real adapter will be selected instead with
 * {@code @ConditionalOnProperty} when it exists (there is no {@code radio.adapters.mode} switch yet).
 */
@Component
public class SimulatedHceGateway implements IHceGateway {

    static final int MAX_FAILURES = 20;

    static final String FIND_PATIENT_OPERATION = "findPatient";

    static final String UNAVAILABLE_MESSAGE = "The HCE / admission system cannot be reached";

    static final String TIMEOUT_MESSAGE = "The HCE / admission system did not answer in time";

    static final String ERROR_MESSAGE = "The HCE / admission system returned an invalid answer";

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
    private final FailureMode mode;
    private volatile boolean lastCallFailed;

    /**
     * Creates the simulator.
     *
     * @param configuredMode {@code up}, {@code unavailable}, {@code timeout} or {@code error}
     *                       (property {@code radio.hce.simulator.mode})
     * @param legacyDown     legacy property {@code radio.hce.simulator.down}; {@code true} is an alias for
     *                       {@code unavailable}
     */
    public SimulatedHceGateway(@Value("${radio.hce.simulator.mode:up}") String configuredMode,
                               @Value("${radio.hce.simulator.down:false}") boolean legacyDown) {
        this.mode = legacyDown ? FailureMode.UNAVAILABLE : FailureMode.parse(configuredMode);
        this.lastCallFailed = false;
        PATIENTS.forEach(patient -> patientsByIdentifier.put(patient.identifier(), patient));
    }

    @Override
    public Optional<HcePatientDto> findPatient(String identifier) {
        if (identifier == null || identifier.isBlank()) {
            return Optional.empty();
        }
        if (mode != FailureMode.UP) {
            recordFailure(FIND_PATIENT_OPERATION, mode.message);
            throw new HceUnavailableException(mode.message);
        }
        synchronized (lock) {
            lastCallFailed = false;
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

    private enum FailureMode {
        UP("up", null),
        UNAVAILABLE("unavailable", UNAVAILABLE_MESSAGE),
        TIMEOUT("timeout", TIMEOUT_MESSAGE),
        ERROR("error", ERROR_MESSAGE);

        private final String value;
        private final String message;

        FailureMode(String value, String message) {
            this.value = value;
            this.message = message;
        }

        private static FailureMode parse(String configuredMode) {
            String value = configuredMode == null ? "" : configuredMode.trim().toLowerCase(Locale.ROOT);
            for (FailureMode mode : values()) {
                if (mode.value.equals(value)) {
                    return mode;
                }
            }
            throw new IllegalArgumentException("Unsupported HCE simulator mode: " + configuredMode);
        }
    }
}
