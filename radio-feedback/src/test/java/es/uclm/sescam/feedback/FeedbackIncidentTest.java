package es.uclm.sescam.feedback;

import es.uclm.sescam.feedback.api.IncidentDto;
import es.uclm.sescam.feedback.api.IncidentStatus;
import es.uclm.sescam.feedback.domain.FeedbackIncident;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class FeedbackIncidentTest {

    @Test
    void mapsAnUnsavedIncidentWithoutAnAppointment() {
        Instant createdAt = Instant.parse("2026-12-14T09:00:00Z");
        FeedbackIncident incident = FeedbackIncident.create(
                "DEMO-PATIENT-001", "The waiting room was full", null, createdAt);

        assertThat(incident.getId()).isNull();
        assertThat(incident.getPatientId()).isEqualTo("DEMO-PATIENT-001");
        assertThat(incident.getDescription()).isEqualTo("The waiting room was full");
        assertThat(incident.getAppointmentId()).isNull();
        assertThat(incident.getStatus()).isEqualTo(IncidentStatus.OPEN);
        assertThat(incident.getCreatedAt()).isEqualTo(createdAt);
        assertThat(incident.toDto()).isEqualTo(new IncidentDto(
                0L, "DEMO-PATIENT-001", "The waiting room was full", Optional.empty(),
                IncidentStatus.OPEN, createdAt));
    }
}
