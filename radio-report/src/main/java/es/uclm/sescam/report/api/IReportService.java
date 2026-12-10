package es.uclm.sescam.report.api;

import java.util.List;
import java.util.Optional;

/**
 * Public contract of the diagnostic reports (CU-09; the history of the patient, CU-03, comes in iteration 5).
 *
 * <p>A report belongs to one request and has numbered versions. At most one version is an unsigned draft, which can be
 * saved as many times as needed; each save changes its {@code revision}. Signing freezes the draft as a signed version
 * that is never overwritten (Law 41/2002): editing a signed report creates a new draft, version n+1.
 *
 * <p>Only the assigned physician of the request, who is the physician who prescribed it (D-47), reads and writes its
 * report, while the request is {@code PERFORMED} and also once it is {@code REPORTED}; every read and change is audited
 * (D-10). The status of the request is changed only by {@code IRequestService.markReported} (D-07).
 */
public interface IReportService {

    /**
     * Returns the current report of a request: its unsigned draft if there is one, otherwise its last signed version.
     * The UI shows it as {@code NONE} (empty), {@code DRAFT vN} or {@code SIGNED vN}.
     *
     * @param requestId identifier of the request
     * @return the current report, or empty if the request exists but has no report yet
     * @throws es.uclm.sescam.common.api.NotFoundException if the request does not exist
     * @throws es.uclm.sescam.common.api.ForbiddenOperationException if the request belongs to another physician
     */
    Optional<ReportDto> getReport(long requestId);

    /**
     * Returns the signed versions of the report of a request, read only (A2 of CU-09).
     *
     * @param requestId identifier of the request
     * @return the signed versions, oldest first, all in {@link ReportStatus#SIGNED}; empty if none has been signed
     * @throws es.uclm.sescam.common.api.NotFoundException if the request does not exist
     * @throws es.uclm.sescam.common.api.ForbiddenOperationException if the request belongs to another physician
     */
    List<ReportDto> getVersions(long requestId);

    /**
     * Saves the draft of the report of a request. With no draft it creates one: version 1, or version n+1 copied from
     * the last signed version n, which is not changed. With a draft it updates it. Every save gives the draft a new
     * {@code revision}. An empty draft may be saved; it is checked at the signature. Saving changes neither the status
     * of the request nor queues a notice.
     *
     * @param requestId identifier of the request, which must be {@code PERFORMED} or {@code REPORTED}
     * @param content   findings and conclusion; either may be empty
     * @return the saved draft, in {@link ReportStatus#DRAFT}, with its draft id and new revision
     * @throws es.uclm.sescam.common.api.NotFoundException if the request does not exist
     * @throws es.uclm.sescam.common.api.ForbiddenOperationException if the request belongs to another physician
     * @throws ReportRejectedException if the request is not {@code PERFORMED} or {@code REPORTED}
     */
    ReportDto saveDraft(long requestId, ReportContent content);

    /**
     * Signs exactly the draft revision that the physician reviewed. The draft becomes signed version n (signer and
     * time); on the first signature the request becomes {@code REPORTED} ({@code IRequestService.markReported}); the
     * patient gets a {@code REPORT_AVAILABLE} notice ({@code INotificationService.notify}) and the signature is audited,
     * all in one transaction (D-43). A stale or repeated request, whose draft id or revision no longer matches, signs
     * nothing and sends no second notice.
     *
     * @param reportId         identifier of the report
     * @param draftId          identifier of the reviewed draft, as returned by {@link #saveDraft} or {@link #getReport}
     * @param expectedRevision revision of that draft that was reviewed
     * @return the signed version, in {@link ReportStatus#SIGNED}
     * @throws es.uclm.sescam.common.api.NotFoundException if the report does not exist
     * @throws es.uclm.sescam.common.api.ForbiddenOperationException if its request belongs to another physician
     * @throws ReportRejectedException if there is no unsigned draft, the draft or its revision has been replaced or
     *                                 already signed, the draft is empty, or the request is not {@code PERFORMED} or
     *                                 {@code REPORTED} (the reason says which)
     */
    ReportDto sign(long reportId, long draftId, long expectedRevision);

    // ----- Iteration 5 contracts (#194). Default methods until CU-03-S (#209) implements them in ReportService. -----

    /**
     * Returns the test history of the patient of the session (CU-03): their performed and reported tests, newest
     * first, with the state of the report. The patient is the user of the session, whose id is their health card number
     * (D-44); there is no patient parameter, so another patient's tests can never be asked for. Only the patient role.
     * The read is audited (D-10). Added by the iteration 5 contracts.
     *
     * @param filter period and test type; {@link HistoryFilter#all()} for none
     * @return the tests, or an empty list if the patient has none or none matches
     * @throws InvalidHistoryFilterException if {@code to} is before {@code from}
     */
    default List<PatientTestDto> getPatientHistory(HistoryFilter filter) {
        throw new UnsupportedOperationException("Not implemented yet: CU-03-S (#209)");
    }

    /**
     * Returns the report of a test of the patient of the session (step 3 of CU-03): its last signed version, read only.
     * A newer draft is never shown and does not change the version returned. Only the patient role; every access,
     * allowed or denied, is audited (D-10). Added by the iteration 5 contracts.
     *
     * @param requestId identifier of the request of the test
     * @return the last signed version, in {@link ReportStatus#SIGNED}; empty if the test has no signed version yet, which
     *         the client shows as "report pending" (A2 of CU-03)
     * @throws es.uclm.sescam.common.api.NotFoundException if the test does not exist or has not been performed
     * @throws es.uclm.sescam.common.api.ForbiddenOperationException if the test belongs to another patient (the denied
     *                                                                access is audited)
     */
    default Optional<ReportDto> getPatientReport(long requestId) {
        throw new UnsupportedOperationException("Not implemented yet: CU-03-S (#209)");
    }
}
