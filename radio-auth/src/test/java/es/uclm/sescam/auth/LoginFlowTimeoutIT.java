package es.uclm.sescam.auth;

import es.uclm.sescam.ssoadapter.infrastructure.SimulatedSsoGateway;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@SpringBootTest(classes = AuthTestApplication.class, properties = "radio.sso.simulator.mode=timeout")
@AutoConfigureMockMvc
@Import(SimulatedSsoGateway.class)
class LoginFlowTimeoutIT extends AbstractSsoFailureLoginFlowIT {
}
