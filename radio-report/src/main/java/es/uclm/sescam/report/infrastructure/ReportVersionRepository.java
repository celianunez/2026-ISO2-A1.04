package es.uclm.sescam.report.infrastructure;

import es.uclm.sescam.report.domain.ReportVersion;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ReportVersionRepository extends JpaRepository<ReportVersion, Long> {

    Optional<ReportVersion> findFirstByRequestIdOrderByNumberDesc(long requestId);

    List<ReportVersion> findByRequestIdAndSignedAtIsNotNullOrderByNumberAsc(long requestId);

    boolean existsByRequestIdAndSignedAtIsNotNull(long requestId);

    Optional<ReportVersion> findFirstByRequestIdAndSignedAtIsNotNullOrderByNumberDesc(long requestId);
}
