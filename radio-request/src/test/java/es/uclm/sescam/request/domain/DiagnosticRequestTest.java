package es.uclm.sescam.request.domain;

import es.uclm.sescam.request.api.IllegalStatusTransitionException;
import es.uclm.sescam.request.api.RequestStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** CU-06-S test case 9: the status machine of a request (D-07). */
class DiagnosticRequestTest {

    private static DiagnosticRequest newRequest() {
        return new DiagnosticRequest("DEMO-PATIENT-001", "RX-THORAX", "Indication", "Justification", "URGENT",
                "physician01", Instant.parse("2026-12-02T09:00:00Z"));
    }

    @Test
    @DisplayName("9 a new request is pending and goes PENDING → SCHEDULED → PENDING")
    void movesBetweenPendingAndScheduled() {
        DiagnosticRequest request = newRequest();
        assertThat(request.getStatus()).isEqualTo(RequestStatus.PENDING_APPOINTMENT);

        request.schedule();
        assertThat(request.getStatus()).isEqualTo(RequestStatus.SCHEDULED);

        request.unschedule();
        assertThat(request.getStatus()).isEqualTo(RequestStatus.PENDING_APPOINTMENT);
    }

    @Test
    @DisplayName("9b SCHEDULED → SCHEDULED is not allowed")
    void cannotBeScheduledTwice() {
        DiagnosticRequest request = newRequest();
        request.schedule();

        assertThatThrownBy(request::schedule)
                .isInstanceOf(IllegalStatusTransitionException.class)
                .hasMessageContaining("SCHEDULED to SCHEDULED");
        assertThat(request.getStatus()).isEqualTo(RequestStatus.SCHEDULED);
    }

    @Test
    @DisplayName("9c a pending request cannot be unscheduled")
    void cannotUnscheduleAPendingRequest() {
        DiagnosticRequest request = newRequest();

        assertThatThrownBy(request::unschedule)
                .isInstanceOf(IllegalStatusTransitionException.class)
                .hasMessageContaining("PENDING_APPOINTMENT to PENDING_APPOINTMENT");
        assertThat(request.getStatus()).isEqualTo(RequestStatus.PENDING_APPOINTMENT);
    }

    @Test
    @DisplayName("9e SCHEDULED → PERFORMED → REPORTED (iteration 4)")
    void isPerformedAndThenReported() {
        DiagnosticRequest request = newRequest();
        request.schedule();

        request.perform();
        assertThat(request.getStatus()).isEqualTo(RequestStatus.PERFORMED);

        request.report();
        assertThat(request.getStatus()).isEqualTo(RequestStatus.REPORTED);
    }

    @Test
    @DisplayName("9f only a scheduled request is performed and only a performed one is reported")
    void rejectsPerformAndReportFromTheWrongStatus() {
        DiagnosticRequest pending = newRequest();
        assertThatThrownBy(pending::perform).isInstanceOf(IllegalStatusTransitionException.class)
                .hasMessageContaining("PENDING_APPOINTMENT to PERFORMED");
        assertThatThrownBy(pending::report).isInstanceOf(IllegalStatusTransitionException.class)
                .hasMessageContaining("PENDING_APPOINTMENT to REPORTED");

        DiagnosticRequest reported = newRequest();
        reported.schedule();
        reported.perform();
        reported.report();
        assertThatThrownBy(reported::perform).isInstanceOf(IllegalStatusTransitionException.class);
        assertThatThrownBy(reported::report).isInstanceOf(IllegalStatusTransitionException.class)
                .hasMessageContaining("REPORTED to REPORTED");
        assertThat(reported.getStatus()).isEqualTo(RequestStatus.REPORTED);
    }

    @Test
    @DisplayName("9d the DTO carries every field")
    void exposesItsFieldsInTheDto() {
        assertThat(newRequest().toDto()).satisfies(dto -> {
            assertThat(dto.patientId()).isEqualTo("DEMO-PATIENT-001");
            assertThat(dto.testTypeCode()).isEqualTo("RX-THORAX");
            assertThat(dto.clinicalIndication()).isEqualTo("Indication");
            assertThat(dto.justification()).isEqualTo("Justification");
            assertThat(dto.priority()).isEqualTo("URGENT");
            assertThat(dto.status()).isEqualTo(RequestStatus.PENDING_APPOINTMENT);
            assertThat(dto.physicianId()).isEqualTo("physician01");
        });
    }
}
