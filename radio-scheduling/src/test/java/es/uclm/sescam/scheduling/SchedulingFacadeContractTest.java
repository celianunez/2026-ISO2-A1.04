package es.uclm.sescam.scheduling;

import es.uclm.sescam.scheduling.api.ISchedulingService;
import es.uclm.sescam.scheduling.api.ReassignmentDto;
import es.uclm.sescam.scheduling.api.WorklistFilter;
import es.uclm.sescam.scheduling.application.AdmissionsAppointmentService;
import es.uclm.sescam.scheduling.application.AppointmentLookupService;
import es.uclm.sescam.scheduling.application.DailyWorklistService;
import es.uclm.sescam.scheduling.application.PatientAppointmentService;
import es.uclm.sescam.scheduling.application.SchedulingFacade;
import es.uclm.sescam.scheduling.application.SchedulingService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@SpringJUnitConfig({SchedulingFacade.class, SchedulingFacadeContractTest.MethodSecurity.class})
class SchedulingFacadeContractTest {

    private static final String PATIENT_ID = "DEMO-PATIENT-001";
    private static final String ROOM = "RX-1";
    private static final LocalDate DATE = LocalDate.of(2026, 12, 7);
    private static final LocalDateTime START = DATE.atTime(9, 0);

    @Autowired
    private ISchedulingService scheduling;

    @MockitoBean
    private SchedulingService booking;

    @MockitoBean
    private PatientAppointmentService patients;

    @MockitoBean
    private AdmissionsAppointmentService admissions;

    @MockitoBean
    private AppointmentLookupService lookups;

    @MockitoBean
    private DailyWorklistService worklist;

    @Test
    @WithMockUser(roles = "PATIENT")
    void patientOperationsUseThePatientServiceAndCannotUseAdmissionsOperations() {
        scheduling.getPatientAppointments(PATIENT_ID);
        scheduling.getPatientAppointmentsInAnyStatus(PATIENT_ID);
        scheduling.confirm(17L);
        scheduling.cancel(17L, "Unavailable");
        scheduling.requestChange(17L, "Prefer an afternoon");

        verify(patients).getPatientAppointments(PATIENT_ID);
        verify(patients).getPatientAppointmentsInAnyStatus(PATIENT_ID);
        verify(patients).confirm(17L);
        verify(patients).cancel(17L, "Unavailable");
        verify(patients).requestChange(17L, "Prefer an afternoon");

        assertThrows(AccessDeniedException.class, () -> scheduling.findFreeSlots("RX-THORAX", DATE, DATE));
        assertThrows(AccessDeniedException.class, () -> scheduling.book(42L, ROOM, START));
        assertThrows(AccessDeniedException.class, () -> scheduling.reschedule(17L, ROOM, START));
        assertThrows(AccessDeniedException.class, scheduling::getPendingChangeRequests);
        assertThrows(AccessDeniedException.class, scheduling::getWaitingList);
        assertThrows(AccessDeniedException.class, scheduling::getFreedSlotProposals);
        assertThrows(AccessDeniedException.class, () -> scheduling.acceptChange(2L, ROOM, START));
        assertThrows(AccessDeniedException.class, () -> scheduling.rejectChange(2L, "No available slot"));
        assertThrows(AccessDeniedException.class, () -> scheduling.getDailyWorklist(DATE, WorklistFilter.all()));
        assertThrows(AccessDeniedException.class, () -> scheduling.reassign(17L, new ReassignmentDto(ROOM, null)));
        verifyNoInteractions(booking, admissions, worklist);
    }

    @Test
    @WithMockUser(roles = "ADMISSIONS")
    void admissionsUsesBookingAndAdmissionsServices() {
        scheduling.findFreeSlots("RX-THORAX", DATE, DATE);
        scheduling.book(42L, ROOM, START);
        scheduling.getPatientAppointments(PATIENT_ID);
        scheduling.cancel(17L, null);
        scheduling.reschedule(17L, ROOM, START);
        scheduling.getPendingChangeRequests();
        scheduling.getWaitingList();
        scheduling.getFreedSlotProposals();
        scheduling.acceptChange(2L, ROOM, START);
        scheduling.rejectChange(2L, "No available slot");
        scheduling.getDailyWorklist(DATE, WorklistFilter.all());
        scheduling.reassign(17L, new ReassignmentDto(ROOM, "DEMO-PROFESSIONAL-01"));

        verify(booking).findFreeSlots("RX-THORAX", DATE, DATE);
        verify(booking).book(42L, ROOM, START);
        verify(admissions).getPatientAppointments(PATIENT_ID);
        verify(admissions).cancel(17L, null);
        verify(admissions).reschedule(17L, ROOM, START);
        verify(admissions).getPendingChangeRequests();
        verify(admissions).getWaitingList();
        verify(admissions).getFreedSlotProposals();
        verify(admissions).acceptChange(2L, ROOM, START);
        verify(admissions).rejectChange(2L, "No available slot");
        verify(worklist).getDailyWorklist(DATE, WorklistFilter.all());
        verify(worklist).reassign(17L, new ReassignmentDto(ROOM, "DEMO-PROFESSIONAL-01"));

        assertThrows(AccessDeniedException.class, () -> scheduling.confirm(17L));
        assertThrows(AccessDeniedException.class, () -> scheduling.requestChange(17L, "Prefer an afternoon"));
        verifyNoInteractions(patients);
    }

    @Test
    @WithMockUser(roles = "PHYSICIAN")
    void otherRolesCannotReadOrCancelAppointments() {
        assertThrows(AccessDeniedException.class, () -> scheduling.getPatientAppointments(PATIENT_ID));
        assertThrows(AccessDeniedException.class, () -> scheduling.getPatientAppointmentsInAnyStatus(PATIENT_ID));
        assertThrows(AccessDeniedException.class, () -> scheduling.cancel(17L, null));
        assertThrows(AccessDeniedException.class, () -> scheduling.getDailyWorklist(DATE, WorklistFilter.all()));
        assertThrows(AccessDeniedException.class, () -> scheduling.reassign(17L, new ReassignmentDto(ROOM, null)));
        verifyNoInteractions(booking, patients, admissions, worklist);
    }

    @Test
    @WithMockUser(roles = "PHYSICIAN")
    void aPhysicianConsultsTheFreeSlotsButCannotBook() {
        scheduling.findFreeSlots("RX-THORAX", DATE, DATE);

        verify(booking).findFreeSlots("RX-THORAX", DATE, DATE);
        assertThrows(AccessDeniedException.class, () -> scheduling.book(42L, ROOM, START));
    }

    @Test
    @WithMockUser(roles = "PHYSICIAN")
    void theLookupsOfD49AndD50DelegateWithoutARoleCheckOfTheirOwn() {
        scheduling.findCurrentAppointmentByRequestId(42L);
        scheduling.findAppointmentById(17L);
        scheduling.findAppointmentForUpdate(18L);

        verify(lookups).findCurrentByRequestId(42L);
        verify(lookups).findById(17L);
        verify(lookups).findForUpdate(18L);
        verifyNoInteractions(booking, patients, admissions);
    }

    @Test
    @WithMockUser(roles = "PHYSICIAN")
    void theOwnershipLookupOfD68DelegatesWithoutARoleCheckOfItsOwn() {
        scheduling.findAppointmentOwnership(17L);

        verify(lookups).findOwnership(17L);
        verifyNoInteractions(booking, patients, admissions);
    }

    @Configuration(proxyBeanMethods = false)
    @EnableMethodSecurity
    static class MethodSecurity {
    }
}
