package es.uclm.sescam.patient;

import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = "radio.hce.simulator.mode=timeout")
class PatientHceTimeoutTest extends AbstractPatientHceFailureTest {

    @Override
    String expectedFailureMessage() {
        return "The HCE / admission system did not answer in time";
    }
}
