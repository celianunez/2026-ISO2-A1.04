package es.uclm.sescam.ssoadapter.infrastructure;

import es.uclm.sescam.ssoadapter.api.CorporateIdentityDto;
import es.uclm.sescam.ssoadapter.api.ISsoGateway;
import es.uclm.sescam.ssoadapter.api.InvalidSsoTokenException;
import es.uclm.sescam.ssoadapter.api.SsoUnavailableException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Simulated corporate SSO (D-08, D-27): the only {@link ISsoGateway} while {@code radio.adapters.mode} is
 * {@code simulator}.
 *
 * <p>It knows the fictitious users agreed with CU-18 (the same ids as the seed users of {@code radio-auth}). The token
 * of a user is {@code token-<userId>}; {@code token-expired} and any other token are rejected. The
 * {@code radio.sso.simulator.mode} property injects an unavailable, timeout or error response without waiting for real
 * time. The legacy {@code radio.sso.simulator.down=true} property remains an alias for {@code unavailable}.
 *
 * <p>A patient logs in with their health card number, so their user id is their patient identifier of CU-12 (D-44):
 * the demo patients are the fictitious patients of the HCE simulator.
 */
@Component
public class SimulatedSsoGateway implements ISsoGateway {

    static final String TOKEN_PREFIX = "token-";

    static final String EXPIRED_TOKEN = "token-expired";

    static final String UNAVAILABLE_MESSAGE = "The corporate SSO cannot be reached";

    static final String TIMEOUT_MESSAGE = "The corporate SSO did not answer in time";

    static final String ERROR_MESSAGE = "The corporate SSO returned an invalid answer";

    static final List<CorporateIdentityDto> USERS = List.of(
            new CorporateIdentityDto("DEMO-PATIENT-001", "Demo Patient One"),
            new CorporateIdentityDto("DEMO-PATIENT-002", "Demo Patient Two"),
            new CorporateIdentityDto("physician01", "Demo Physician One"),
            new CorporateIdentityDto("physician02", "Demo Physician Two"),
            new CorporateIdentityDto("admissions01", "Demo Admissions One"),
            new CorporateIdentityDto("admin01", "Demo Administrator"),
            new CorporateIdentityDto("physicianadmin01", "Demo Physician Administrator"),
            new CorporateIdentityDto("norole01", "Demo No Role"));

    private final Map<String, CorporateIdentityDto> identitiesByToken = new LinkedHashMap<>();

    private final FailureMode mode;

    /**
     * Creates the simulator.
     *
     * @param configuredMode {@code up}, {@code unavailable}, {@code timeout} or {@code error}
     *                       (property {@code radio.sso.simulator.mode})
     * @param legacyDown     legacy property {@code radio.sso.simulator.down}; {@code true} is an alias for
     *                       {@code unavailable}
     */
    public SimulatedSsoGateway(@Value("${radio.sso.simulator.mode:up}") String configuredMode,
                               @Value("${radio.sso.simulator.down:false}") boolean legacyDown) {
        this.mode = legacyDown ? FailureMode.UNAVAILABLE : FailureMode.parse(configuredMode);
        USERS.forEach(identity -> identitiesByToken.put(TOKEN_PREFIX + identity.userId(), identity));
    }

    @Override
    public CorporateIdentityDto authenticate(String token) {
        failIfConfigured();
        return find(token).orElseThrow(() -> new InvalidSsoTokenException(EXPIRED_TOKEN.equals(token)
                ? "The SSO token has expired"
                : "The SSO token is not recognised"));
    }

    @Override
    public Optional<CorporateIdentityDto> getCorporateIdentity(String token) {
        failIfConfigured();
        return find(token);
    }

    private Optional<CorporateIdentityDto> find(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(identitiesByToken.get(token));
    }

    private void failIfConfigured() {
        if (mode != FailureMode.UP) {
            throw new SsoUnavailableException(mode.message);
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
            throw new IllegalArgumentException("Unsupported SSO simulator mode: " + configuredMode);
        }
    }
}
