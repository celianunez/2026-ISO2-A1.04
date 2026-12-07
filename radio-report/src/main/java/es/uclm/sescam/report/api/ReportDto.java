package es.uclm.sescam.report.api;

import java.time.Instant;
import java.util.Optional;

/**
 * A version of the report of a request, as returned by {@link IReportService}: the current draft or a signed version.
 *
 * @param reportId   identifier of the report (one per request)
 * @param requestId  identifier of the request
 * @param status     {@link ReportStatus#DRAFT} or {@link ReportStatus#SIGNED}
 * @param version    number of the version, from 1
 * @param draftId    identifier of the draft, to sign it; empty for a signed version
 * @param revision   revision of the draft, which changes on every save; for a signed version, the revision that was
 *                   signed
 * @param findings   findings of the test; empty if none
 * @param conclusion diagnostic conclusion; empty if none
 * @param signerId   user id of the physician who signed it; empty for a draft
 * @param signedAt   when it was signed; empty for a draft
 * @param updatedAt  when the draft was last saved, or when the version was signed
 */
public record ReportDto(
        long reportId,
        long requestId,
        ReportStatus status,
        int version,
        Optional<Long> draftId,
        long revision,
        String findings,
        String conclusion,
        Optional<String> signerId,
        Optional<Instant> signedAt,
        Instant updatedAt) {
}
