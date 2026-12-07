package es.uclm.sescam.execution.infrastructure;

import es.uclm.sescam.execution.domain.Execution;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

/** Persistence of the executions and, through them, of their incidents. */
public interface ExecutionRepository extends JpaRepository<Execution, Long> {

    /** Whether the appointment already has an execution (one per appointment). */
    boolean existsByAppointmentId(long appointmentId);

    /**
     * The execution of a request. A request has at most one: only a {@code SCHEDULED} request gets one, and recording
     * it makes the request {@code PERFORMED}.
     */
    Optional<Execution> findFirstByRequestIdOrderByIdDesc(long requestId);
}
