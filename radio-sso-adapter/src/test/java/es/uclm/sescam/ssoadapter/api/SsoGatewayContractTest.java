package es.uclm.sescam.ssoadapter.api;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Contract test of {@link ISsoGateway} (O4 of the CFG-01 gate, #101): the behaviour its Javadoc promises, for any
 * implementation.
 *
 * <p>It depends only on the {@code api} package, so the simulator and a future real adapter run the same tests (D-08):
 * each implementation extends this class and says how to build a reachable and an unreachable gateway, and which
 * tokens are valid, unknown and expired for it.
 */
public abstract class SsoGatewayContractTest {

    /**
     * Returns a gateway whose SSO can be reached.
     *
     * @return the implementation under test, reachable
     */
    protected abstract ISsoGateway reachableGateway();

    /**
     * Returns a gateway whose SSO cannot be reached.
     *
     * @return the implementation under test, unreachable
     */
    protected abstract ISsoGateway unreachableGateway();

    /**
     * Returns a token that the SSO accepts.
     *
     * @return a valid token
     */
    protected abstract String validToken();

    /**
     * Returns the identity that owns {@link #validToken()}.
     *
     * @return the expected identity
     */
    protected abstract CorporateIdentityDto identityOfValidToken();

    /**
     * Returns a token that the SSO has never issued.
     *
     * @return an unknown token
     */
    protected abstract String unknownToken();

    /**
     * Returns a token that the SSO issued but that has expired.
     *
     * @return an expired token
     */
    protected abstract String expiredToken();

    @Test
    void authenticateReturnsTheIdentityOfAValidToken() {
        assertThat(reachableGateway().authenticate(validToken())).isEqualTo(identityOfValidToken());
    }

    @Test
    void getCorporateIdentityReturnsTheSameIdentityAsAuthenticate() {
        ISsoGateway sso = reachableGateway();

        assertThat(sso.getCorporateIdentity(validToken())).contains(sso.authenticate(validToken()));
    }

    @Test
    void authenticateRejectsAnUnknownToken() {
        assertThatThrownBy(() -> reachableGateway().authenticate(unknownToken()))
                .isInstanceOf(InvalidSsoTokenException.class);
    }

    @Test
    void authenticateRejectsAnExpiredToken() {
        assertThatThrownBy(() -> reachableGateway().authenticate(expiredToken()))
                .isInstanceOf(InvalidSsoTokenException.class);
    }

    @Test
    void getCorporateIdentityIsEmptyForAnUnknownOrExpiredTokenWithoutFailing() {
        ISsoGateway sso = reachableGateway();

        assertThat(sso.getCorporateIdentity(unknownToken())).isEmpty();
        assertThat(sso.getCorporateIdentity(expiredToken())).isEmpty();
    }

    @Test
    void bothOperationsFailWhenTheSsoCannotBeReached() {
        ISsoGateway sso = unreachableGateway();

        assertThatThrownBy(() -> sso.authenticate(validToken())).isInstanceOf(SsoUnavailableException.class);
        assertThatThrownBy(() -> sso.getCorporateIdentity(validToken())).isInstanceOf(SsoUnavailableException.class);
    }
}
