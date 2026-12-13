package es.uclm.sescam.scheduling.application;

import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.common.api.UserRef;
import es.uclm.sescam.scheduling.api.AppointmentDto;
import es.uclm.sescam.scheduling.api.AppointmentStatus;
import es.uclm.sescam.scheduling.api.ChangeRequestStatus;
import es.uclm.sescam.scheduling.domain.Appointment;
import es.uclm.sescam.scheduling.domain.AppointmentChangeRequest;
import es.uclm.sescam.scheduling.domain.Slot;
import es.uclm.sescam.scheduling.infrastructure.AppointmentChangeRequestRepository;
import es.uclm.sescam.scheduling.infrastructure.AppointmentRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The read-only lookups of D-49: the current appointment of a request and an appointment by id, audited. */
class AppointmentLookupServiceTest {

    private static final LocalDateTime START = LocalDateTime.of(2026, 12, 9, 9, 0);

    private final AppointmentRepository appointments = mock(AppointmentRepository.class);
    private final AppointmentChangeRequestRepository changes = mock(AppointmentChangeRequestRepository.class);
    private final IAuditService audit = mock(IAuditService.class);
    private final AppointmentLookupService lookups = new AppointmentLookupService(appointments, changes, audit);

    @AfterEach
    void clearSession() {
        SecurityContextHolder.clearContext();
    }

    private static Appointment appointment(long id, AppointmentStatus status) {
        Appointment appointment = mock(Appointment.class);
        when(appointment.getId()).thenReturn(id);
        when(appointment.getRequestId()).thenReturn(42L);
        when(appointment.getPatientId()).thenReturn("DEMO-PATIENT-001");
        when(appointment.getTestTypeCode()).thenReturn("RX-THORAX");
        when(appointment.getSlot()).thenReturn(new Slot("RX-1", START, START.plusMinutes(10)));
        when(appointment.getBookedAt()).thenReturn(Instant.parse("2026-12-06T08:00:00Z"));
        when(appointment.getStatus()).thenReturn(status);
        return appointment;
    }

    @Test
    @DisplayName("the current appointment of a request excludes the cancelled ones and is audited by the reader")
    void findsTheCurrentAppointmentOfARequest() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("physician01",
                "", AuthorityUtils.createAuthorityList("ROLE_PHYSICIAN")));
        Appointment booked = appointment(17L, AppointmentStatus.BOOKED);
        when(appointments.findFirstByRequestIdAndStatusNotOrderByIdDesc(42L, AppointmentStatus.CANCELLED))
                .thenReturn(Optional.of(booked));
        AppointmentChangeRequest change = mock(AppointmentChangeRequest.class);
        when(change.getStatus()).thenReturn(ChangeRequestStatus.PENDING);
        when(changes.findFirstByAppointmentIdOrderByIdDesc(17L)).thenReturn(Optional.of(change));

        Optional<AppointmentDto> found = lookups.findCurrentByRequestId(42L);

        assertThat(found).hasValueSatisfying(dto -> {
            assertThat(dto.id()).isEqualTo(17L);
            assertThat(dto.requestId()).isEqualTo(42L);
            assertThat(dto.slot().roomCode()).isEqualTo("RX-1");
            assertThat(dto.slot().startsAt()).isEqualTo(START);
            assertThat(dto.status()).isEqualTo(AppointmentStatus.BOOKED);
            assertThat(dto.changeRequest()).contains(ChangeRequestStatus.PENDING);
        });
        verify(audit).record(new UserRef("physician01", "physician01", Role.PHYSICIAN), "READ",
                "patient/DEMO-PATIENT-001/appointment/17");
    }

    @Test
    @DisplayName("a request without a current appointment gives empty and audits nothing")
    void aRequestWithoutAppointmentIsEmpty() {
        when(appointments.findFirstByRequestIdAndStatusNotOrderByIdDesc(42L, AppointmentStatus.CANCELLED))
                .thenReturn(Optional.empty());

        assertThat(lookups.findCurrentByRequestId(42L)).isEmpty();
        verify(audit, never()).record(any(), anyString(), anyString());
    }

    @Test
    @DisplayName("an appointment by id is returned in any status, also cancelled; an unknown id is empty")
    void findsAnAppointmentByIdInAnyStatus() {
        Appointment cancelled = appointment(17L, AppointmentStatus.CANCELLED);
        when(appointments.findById(17L)).thenReturn(Optional.of(cancelled));
        when(changes.findFirstByAppointmentIdOrderByIdDesc(17L)).thenReturn(Optional.empty());
        when(appointments.findById(99L)).thenReturn(Optional.empty());

        assertThat(lookups.findById(17L)).map(AppointmentDto::status).contains(AppointmentStatus.CANCELLED);
        assertThat(lookups.findById(17L)).map(AppointmentDto::changeRequest).contains(Optional.empty());
        assertThat(lookups.findById(99L)).isEmpty();
        verify(audit, org.mockito.Mockito.times(2)).record(null, "READ", "patient/DEMO-PATIENT-001/appointment/17");
    }

    @Test
    @DisplayName("D-50: the locking lookup reads with the lock of the repository, in any status, and audits the read")
    void findsAnAppointmentForUpdate() {
        Appointment booked = appointment(17L, AppointmentStatus.BOOKED);
        when(appointments.findForUpdate(17L)).thenReturn(Optional.of(booked));
        when(changes.findFirstByAppointmentIdOrderByIdDesc(17L)).thenReturn(Optional.empty());
        when(appointments.findForUpdate(99L)).thenReturn(Optional.empty());

        assertThat(lookups.findForUpdate(17L)).map(AppointmentDto::status).contains(AppointmentStatus.BOOKED);
        assertThat(lookups.findForUpdate(99L)).isEmpty();
        verify(appointments, never()).findById(anyLong());
        verify(audit).record(null, "READ", "patient/DEMO-PATIENT-001/appointment/17");
    }

    @Test
    @DisplayName("D-69: the ownership lookup returns the patient and the status and audits nothing")
    void findsTheOwnerOfAnAppointmentWithoutAuditing() {
        Appointment cancelled = appointment(17L, AppointmentStatus.CANCELLED);
        when(appointments.findById(17L)).thenReturn(Optional.of(cancelled));
        when(appointments.findById(99L)).thenReturn(Optional.empty());

        assertThat(lookups.findOwnership(17L)).hasValueSatisfying(ownership -> {
            assertThat(ownership.id()).isEqualTo(17L);
            assertThat(ownership.patientId()).isEqualTo("DEMO-PATIENT-001");
            assertThat(ownership.status()).isEqualTo(AppointmentStatus.CANCELLED);
        });
        assertThat(lookups.findOwnership(99L)).isEmpty();
        // The caller audits the access it allows or denies, so this lookup leaves no entry of its own (D-10, D-69).
        verify(audit, never()).record(any(), anyString(), anyString());
    }
}
