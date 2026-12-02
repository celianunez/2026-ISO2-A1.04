package es.uclm.sescam.patient;

import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = "radio.hce.simulator.mode=error")
class PatientHceErrorTest extends AbstractPatientHceFailureTest {

    @Override
    String expectedFailureMessage() {
        return "The HCE / admission system returned an invalid answer";
    }
}
