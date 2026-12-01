package es.uclm.sescam.patient.infrastructure;

import es.uclm.sescam.patient.domain.Patient;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

/** Stores the local patient record and searches its identifier or name. */
public interface PatientRepository extends JpaRepository<Patient, String> {

    @Query("""
            select p from Patient p
            where (:includeInactive = true or p.active = true)
              and (:text = '' or locate(:text, lower(p.identifier)) = 1 or locate(:text, lower(p.name)) > 0)
            order by lower(p.name), p.identifier
            """)
    List<Patient> search(@Param("text") String text, @Param("includeInactive") boolean includeInactive);
}
