package es.uclm.sescam.hceadapter.infrastructure;

import es.uclm.sescam.hceadapter.api.HceGatewayContractTest;
import es.uclm.sescam.hceadapter.api.HcePatientDto;
import es.uclm.sescam.hceadapter.api.IHceGateway;

import java.time.LocalDate;

/**
 * Runs the contract test of {@link IHceGateway} against the simulator (CU-21-S). A real adapter gets the same check by
 * extending {@link HceGatewayContractTest} in the same way.
 */
class SimulatedHceGatewayContractTest extends HceGatewayContractTest {

    @Override
    protected IHceGateway reachableGateway() {
        return new SimulatedHceGateway("up", false);
    }

    @Override
    protected IHceGateway unreachableGateway() {
        return new SimulatedHceGateway("unavailable", false);
    }

    @Override
    protected String knownIdentifier() {
        return "DEMO-PATIENT-001";
    }

    @Override
    protected HcePatientDto knownPatient() {
        return new HcePatientDto("DEMO-PATIENT-001", "Demo Patient One", LocalDate.of(1980, 1, 1), "female",
                "1 Example Street", "600000001");
    }

    @Override
    protected String unknownIdentifier() {
        return "UNKNOWN-ID";
    }
}
