package es.uclm.sescam.pacsadapter.infrastructure;

import es.uclm.sescam.pacsadapter.api.IPacsGateway;
import es.uclm.sescam.pacsadapter.api.PacsGatewayContractTest;
import es.uclm.sescam.pacsadapter.api.PacsStudyDto;

import java.time.LocalDate;
import java.util.List;

/**
 * Runs the contract test of {@link IPacsGateway} against the simulator (CU-24-S). A real adapter gets the same check
 * by extending {@link PacsGatewayContractTest} in the same way.
 */
class SimulatedPacsGatewayContractTest extends PacsGatewayContractTest {

    @Override
    protected IPacsGateway reachableGateway() {
        return new SimulatedPacsGateway("up", false);
    }

    @Override
    protected IPacsGateway unreachableGateway() {
        return new SimulatedPacsGateway("unavailable", false);
    }

    @Override
    protected long knownRequestId() {
        return 1L;
    }

    @Override
    protected List<PacsStudyDto> knownStudies() {
        return List.of(
                new PacsStudyDto("2.25.1001", "CR", LocalDate.of(2026, 11, 30), "Chest PA"),
                new PacsStudyDto("2.25.1002", "US", LocalDate.of(2026, 11, 28),
                        "Abdominal ultrasound"));
    }

    @Override
    protected long unknownRequestId() {
        return 999L;
    }

    @Override
    protected String knownStudyUid() {
        return "2.25.1001";
    }

    @Override
    protected String unknownStudyUid() {
        return "2.25.9999";
    }
}
