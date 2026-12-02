package es.uclm.sescam.patient;

import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = "radio.hce.simulator.mode=unavailable")
class PatientHceUnavailableTest extends AbstractPatientHceFailureTest {

    @Override
    String expectedFailureMessage() {
        return "The HCE / admission system cannot be reached";
    }
}
