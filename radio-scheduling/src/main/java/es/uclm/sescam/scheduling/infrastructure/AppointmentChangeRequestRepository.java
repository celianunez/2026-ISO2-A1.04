package es.uclm.sescam.scheduling.infrastructure;

import es.uclm.sescam.scheduling.domain.AppointmentChangeRequest;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface AppointmentChangeRequestRepository extends JpaRepository<AppointmentChangeRequest, Long> {

    Optional<AppointmentChangeRequest> findFirstByAppointmentIdOrderByIdDesc(long appointmentId);

    @Query("""
            select c from AppointmentChangeRequest c
            where c.id in (
                select max(latest.id) from AppointmentChangeRequest latest
                where latest.appointment.id in :appointmentIds group by latest.appointment.id
            )
            """)
    List<AppointmentChangeRequest> findLatestForAppointments(@Param("appointmentIds") Collection<Long> appointmentIds);
}
