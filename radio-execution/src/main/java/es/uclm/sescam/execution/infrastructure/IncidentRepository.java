package es.uclm.sescam.execution.infrastructure;

import es.uclm.sescam.execution.domain.Incident;
import org.springframework.data.jpa.repository.JpaRepository;

/** Persistence of the incidents of an execution; they are only inserted, never updated or deleted. */
public interface IncidentRepository extends JpaRepository<Incident, Long> {
}
