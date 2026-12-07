package es.uclm.sescam.pacsadapter.infrastructure;

import es.uclm.sescam.pacsadapter.api.IPacsGateway;
import es.uclm.sescam.pacsadapter.api.PacsFailureDto;
import es.uclm.sescam.pacsadapter.api.PacsStatusDto;
import es.uclm.sescam.pacsadapter.api.PacsStudyDto;
import es.uclm.sescam.pacsadapter.api.PacsUnavailableException;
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
 * Simulated RIS/PACS (D-08, CU-24): the only {@link IPacsGateway} of iteration 4.
 *
 * <p>It knows a small set of fictitious studies keyed by request id (the request id is the accession number of the
 * study). The {@code radio.pacs.simulator.mode} property injects an unavailable, timeout or error response without
 * waiting for real time. The legacy {@code radio.pacs.simulator.down=true} property remains an alias for
 * {@code unavailable}. Failures are kept in memory so the integration status page (CU-24-C) can show them; the adapter
 * never writes to the audit log, the caller does (D-08).
 *
 * <p>Images are never copied or stored (D-12): the simulator only returns study metadata and the URL of the web
 * viewer, which would retrieve the images from the PACS.
 *
 * <p>This bean is registered unconditionally: a future real adapter will be selected instead with
 * {@code @ConditionalOnProperty} when it exists (there is no {@code radio.adapters.mode} switch yet).
 */
@Component
public class SimulatedPacsGateway implements IPacsGateway {

    static final int MAX_FAILURES = 20;

    static final String FIND_STUDIES_OPERATION = "findStudies";

    static final String GET_VIEWER_URL_OPERATION = "getViewerUrl";

    static final String UNAVAILABLE_MESSAGE = "The RIS/PACS cannot be reached";

    static final String TIMEOUT_MESSAGE = "The RIS/PACS did not answer in time";

    static final String ERROR_MESSAGE = "The RIS/PACS returned an invalid answer";

    /** Fictitious studies of the simulator, newest first per request (D-08). */
    static final Map<Long, List<PacsStudyDto>> STUDIES_BY_REQUEST = Map.of(
            1L, List.of(
                    new PacsStudyDto("2.25.1001", "CR", LocalDate.of(2026, 11, 30), "Chest PA"),
                    new PacsStudyDto("2.25.1002", "US", LocalDate.of(2026, 11, 28),
                            "Abdominal ultrasound")),
            2L, List.of(
                    new PacsStudyDto("2.25.2001", "MR", LocalDate.of(2026, 12, 1),
                            "Brain without contrast")));

    private final Map<String, String> viewerUrlByStudyUid = new LinkedHashMap<>();
    private final Deque<PacsFailureDto> failures = new ArrayDeque<>();
    private final Object lock = new Object();
    private final FailureMode mode;
    private volatile boolean lastCallFailed;
    private volatile Instant lastCheck;

    /**
     * Creates the simulator.
     *
     * @param configuredMode {@code up}, {@code unavailable}, {@code timeout} or {@code error}
     *                       (property {@code radio.pacs.simulator.mode})
     * @param legacyDown     legacy property {@code radio.pacs.simulator.down}; {@code true} is an alias for
     *                       {@code unavailable}
     */
    public SimulatedPacsGateway(@Value("${radio.pacs.simulator.mode:up}") String configuredMode,
                                @Value("${radio.pacs.simulator.down:false}") boolean legacyDown) {
        this.mode = legacyDown ? FailureMode.UNAVAILABLE : FailureMode.parse(configuredMode);
        this.lastCallFailed = false;
        STUDIES_BY_REQUEST.values().stream().flatMap(List::stream)
                .forEach(study -> viewerUrlByStudyUid.put(study.studyUid(), viewerUrl(study.studyUid())));
    }

    @Override
    public List<PacsStudyDto> findStudies(long requestId) {
        if (mode != FailureMode.UP) {
            recordFailure(FIND_STUDIES_OPERATION, mode.message);
            throw new PacsUnavailableException(mode.message);
        }
        synchronized (lock) {
            lastCallFailed = false;
            lastCheck = Instant.now();
        }
        return STUDIES_BY_REQUEST.getOrDefault(requestId, List.of());
    }

    @Override
    public Optional<String> getViewerUrl(String studyUid) {
        if (studyUid == null || studyUid.isBlank()) {
            return Optional.empty();
        }
        if (mode != FailureMode.UP) {
            recordFailure(GET_VIEWER_URL_OPERATION, mode.message);
            throw new PacsUnavailableException(mode.message);
        }
        synchronized (lock) {
            lastCallFailed = false;
            lastCheck = Instant.now();
        }
        return Optional.ofNullable(viewerUrlByStudyUid.get(studyUid));
    }

    @Override
    public PacsStatusDto getStatus() {
        synchronized (lock) {
            return new PacsStatusDto(!lastCallFailed, Optional.ofNullable(lastCheck), List.copyOf(failures));
        }
    }

    /**
     * Builds the URL of the web viewer for a study. The viewer retrieves the images from the PACS; nothing is copied
     * (D-12).
     *
     * @param studyUid DICOM study instance UID
     * @return the absolute URL of the viewer
     */
    private static String viewerUrl(String studyUid) {
        return "https://pacs.example.org/viewer?StudyInstanceUID=" + studyUid;
    }

    private void recordFailure(String operation, String message) {
        synchronized (lock) {
            lastCallFailed = true;
            lastCheck = Instant.now();
            failures.addFirst(new PacsFailureDto(Instant.now(), operation, message));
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
            throw new IllegalArgumentException("Unsupported PACS simulator mode: " + configuredMode);
        }
    }
}
