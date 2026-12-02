package es.uclm.sescam.ssoadapter.infrastructure;

import es.uclm.sescam.ssoadapter.api.CorporateIdentityDto;
import es.uclm.sescam.ssoadapter.api.ISsoGateway;
import es.uclm.sescam.ssoadapter.api.SsoGatewayContractTest;

/**
 * Runs the contract test of {@link ISsoGateway} against the simulator (#101). A real adapter gets the same check by
 * extending {@link SsoGatewayContractTest} in the same way.
 */
class SimulatedSsoGatewayContractTest extends SsoGatewayContractTest {

    @Override
    protected ISsoGateway reachableGateway() {
        return new SimulatedSsoGateway("up", false);
    }

    @Override
    protected ISsoGateway unreachableGateway() {
        return new SimulatedSsoGateway("unavailable", false);
    }

    @Override
    protected String validToken() {
        return "token-physician01";
    }

    @Override
    protected CorporateIdentityDto identityOfValidToken() {
        return new CorporateIdentityDto("physician01", "Demo Physician One");
    }

    @Override
    protected String unknownToken() {
        return "token-unknown";
    }

    @Override
    protected String expiredToken() {
        return "token-expired";
    }
}
