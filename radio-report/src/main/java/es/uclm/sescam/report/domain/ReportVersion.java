package es.uclm.sescam.report.domain;

import es.uclm.sescam.report.api.ReportContent;
import es.uclm.sescam.report.api.ReportDto;
import es.uclm.sescam.report.api.ReportRejectedException;
import es.uclm.sescam.report.api.ReportStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.Optional;

import static es.uclm.sescam.report.api.ReportRejectedException.Reason.DRAFT_REPLACED;
import static es.uclm.sescam.report.api.ReportRejectedException.Reason.EMPTY_DRAFT;

@Entity
@Table(name = "report_versions", uniqueConstraints = @UniqueConstraint(columnNames = {"request_id", "version_number"}))
public class ReportVersion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Version
    private Long persistenceVersion;

    @Column(name = "request_id", updatable = false, nullable = false)
    private long requestId;

    @Column(name = "version_number", updatable = false, nullable = false)
    private int number;

    private long revision;

    @Lob
    @Column(nullable = false)
    private String findings;

    @Lob
    @Column(nullable = false)
    private String conclusion;

    private String signerId;
    private Instant signedAt;

    @Column(nullable = false)
    private Instant updatedAt;

    protected ReportVersion() {
    }

    public ReportVersion(long requestId, int number) {
        this.requestId = requestId;
        this.number = number;
    }

    public boolean signed() {
        return signedAt != null;
    }

    public int number() {
        return number;
    }

    public void save(ReportContent content, Instant now) {
        if (signed()) throw new IllegalStateException("A signed version is immutable");
        findings = content.findings() == null ? "" : content.findings();
        conclusion = content.conclusion() == null ? "" : content.conclusion();
        revision++;
        updatedAt = now;
    }

    public void sign(long draftId, long expectedRevision, String physicianId, Instant now) {
        if (signed() || id != draftId || revision != expectedRevision) {
            throw new ReportRejectedException(DRAFT_REPLACED, "The reviewed draft has changed");
        }
        if (findings.isBlank() && conclusion.isBlank()) {
            throw new ReportRejectedException(EMPTY_DRAFT, "The saved draft is empty");
        }
        signerId = physicianId;
        signedAt = now;
        updatedAt = now;
    }

    /** The immutable diagnostic request identifier also identifies its one report. */
    public ReportDto toDto() {
        return new ReportDto(requestId, requestId, signed() ? ReportStatus.SIGNED : ReportStatus.DRAFT,
                number, signed() ? Optional.empty() : Optional.of(id), revision, findings, conclusion,
                Optional.ofNullable(signerId), Optional.ofNullable(signedAt), updatedAt);
    }
}
