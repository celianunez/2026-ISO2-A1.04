package es.uclm.sescam.scheduling.infrastructure;

import es.uclm.sescam.scheduling.api.ChangeRequestStatus;
import es.uclm.sescam.scheduling.domain.AppointmentChangeRequest;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface AppointmentChangeRequestRepository extends JpaRepository<AppointmentChangeRequest, Long> {

    Optional<AppointmentChangeRequest> findFirstByAppointmentIdOrderByIdDesc(long appointmentId);

    /** The change requests in a status, oldest first, with their appointment (CU-26). */
    @Query("select c from AppointmentChangeRequest c join fetch c.appointment where c.status = :status "
            + "order by c.requestedAt asc, c.id asc")
    List<AppointmentChangeRequest> findByStatusOldestFirst(@Param("status") ChangeRequestStatus status);

    /**
     * Reads only the appointment of a change request, without loading the request into the persistence context, so
     * that a later {@link #findForUpdate} returns its state at the time of the lock.
     */
    @Query("select c.appointment.id from AppointmentChangeRequest c where c.id = :id")
    Optional<Long> findAppointmentIdById(@Param("id") long id);

    /** Reads a change request and locks it until the end of the transaction, so two decisions cannot both pass. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from AppointmentChangeRequest c where c.id = :id")
    Optional<AppointmentChangeRequest> findForUpdate(@Param("id") long id);

    @Query("""
            select c from AppointmentChangeRequest c
            where c.id in (
                select max(latest.id) from AppointmentChangeRequest latest
                where latest.appointment.id in :appointmentIds group by latest.appointment.id
            )
            """)
    List<AppointmentChangeRequest> findLatestForAppointments(@Param("appointmentIds") Collection<Long> appointmentIds);
}
