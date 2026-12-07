package es.uclm.sescam.scheduling.infrastructure;

import es.uclm.sescam.scheduling.api.AppointmentStatus;
import es.uclm.sescam.scheduling.domain.Appointment;
import es.uclm.sescam.scheduling.domain.Slot;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.context.ContextConfiguration;

import java.time.Instant;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@ContextConfiguration(classes = AppointmentRepositoryTest.PersistenceConfiguration.class)
class AppointmentRepositoryTest {

    private static final String ROOM = "RX-1";
    private static final LocalDateTime START = LocalDateTime.of(2026, 12, 7, 9, 0);
    private static final LocalDateTime END = START.plusMinutes(10);

    @Autowired private AppointmentRepository appointments;
    @Autowired private TestEntityManager entityManager;

    private long appointmentId;

    @BeforeEach
    void bookSlot() {
        appointmentId = appointments.saveAndFlush(Appointment.book(1, "DEMO-SCHEDULING-001", "RX-THORAX",
                new Slot(ROOM, START, END), Instant.parse("2026-12-03T08:00:00Z"))).getId();
    }

    @Test
    void backToBackAppointmentsDoNotOverlap() {
        assertThat(appointments.existsOverlap(new Slot(ROOM, END, END.plusMinutes(10)))).isFalse();
        assertThat(appointments.existsOverlap(new Slot(ROOM, START.minusMinutes(10), START))).isFalse();
    }

    @Test
    void oneMinuteOfOverlapInTheSameRoomIsDetected() {
        assertThat(appointments.existsOverlap(new Slot(ROOM, END.minusMinutes(1), END.plusMinutes(9)))).isTrue();
    }

    @Test
    void appointmentsInDifferentRoomsDoNotOverlap() {
        assertThat(appointments.existsOverlap(new Slot("US-2", START, END))).isFalse();
    }

    @Test
    void cancelledAppointmentsDoNotOccupyTheirFormerSlot() {
        entityManager.getEntityManager().createQuery("update Appointment a set a.status = :status where a.id = :id")
                .setParameter("status", AppointmentStatus.CANCELLED)
                .setParameter("id", appointmentId)
                .executeUpdate();
        entityManager.clear();

        assertThat(appointments.existsOverlap(new Slot(ROOM, START, END))).isFalse();
    }

    @Test
    void theCurrentAppointmentOfARequestIgnoresCancelledOnesAndOtherRequests() {
        long current = book(7, START.plusHours(1));
        long cancelledLater = book(7, START.plusHours(2));
        cancel(cancelledLater);
        long otherRequest = book(8, START.plusHours(3));
        long onlyCancelled = book(9, START.plusHours(4));
        cancel(onlyCancelled);

        assertThat(cancelledLater).isGreaterThan(current);
        assertThat(appointments.findFirstByRequestIdAndStatusNotOrderByIdDesc(7, AppointmentStatus.CANCELLED))
                .map(Appointment::getId).contains(current);
        assertThat(appointments.findFirstByRequestIdAndStatusNotOrderByIdDesc(8, AppointmentStatus.CANCELLED))
                .map(Appointment::getId).contains(otherRequest);
        assertThat(appointments.findFirstByRequestIdAndStatusNotOrderByIdDesc(9, AppointmentStatus.CANCELLED))
                .isEmpty();
    }

    private long book(long requestId, LocalDateTime start) {
        return appointments.saveAndFlush(Appointment.book(requestId, "DEMO-SCHEDULING-001", "RX-THORAX",
                new Slot(ROOM, start, start.plusMinutes(10)), Instant.parse("2026-12-03T08:00:00Z"))).getId();
    }

    private void cancel(long id) {
        entityManager.getEntityManager().createQuery("update Appointment a set a.status = :status where a.id = :id")
                .setParameter("status", AppointmentStatus.CANCELLED)
                .setParameter("id", id)
                .executeUpdate();
        entityManager.clear();
    }

    @Configuration(proxyBeanMethods = false)
    @EntityScan(basePackageClasses = Appointment.class)
    @EnableJpaRepositories(basePackageClasses = AppointmentRepository.class)
    static class PersistenceConfiguration {
    }
}
