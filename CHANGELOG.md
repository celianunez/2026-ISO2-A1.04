# Changelog

All notable changes to this project are recorded here. Format: [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).
Versioning: [SemVer 2.0.0](https://semver.org/), one version for the whole repository (D-15).
Entries are grouped by module. Each version corresponds to one configuration `CFG-0N`
(map in [`docs/plans/scm-plan.md`](docs/plans/scm-plan.md) §3.1.4).

## [Unreleased]

## [1.0.0] - 2026-12-15 — CFG-07 · Iteration 7 (final release)

Product baseline of the project, cut from `develop` on 14 December 2026, ahead of the 12:00 of 15 December planned in D-70, because the documentation of the repository planned before the cut (#297, #299, #300) was done. No new functionality since the release candidate `1.0.0-rc.1`: one fix of CU-04 and documentation. The coverage gate keeps the release-candidate values (`sqa-plan.md` §5.2.1): 75 % lines and 60 % branches in `domain` + `application`. The final gate is #298.

### radio-app
- CU-04 (#311, #313): the status of *Incidents and surveys* no longer stays at *Loading…* once the page has loaded.

### Documentation
- `DEPLOY-1.0.0-rc.1.md`: the result of the RC gate is PASS ([#298](https://github.com/celianunez/2026-ISO2-A1.04/issues/298#issuecomment-7704355020)).
- Final review of `DECISIONS.md` (#300, #314): the 28 decisions still *Proposed* (D-41 to D-61, D-63 to D-69) are accepted, each with the pull request that merged it and its reviewer, and checked against `1.0.0-rc.1`. No decision is left *Proposed*.

## [1.0.0-rc.1] - 2026-12-14 — CFG-07 · Iteration 7 (release candidate)

Release candidate of the product baseline, cut from `develop` at the code freeze of 14 December 2026 (D-70). No new functionality since the Beta: one fix of CU-17, tests and documentation. The coverage gate rises to the release-candidate values (`sqa-plan.md` §5.2.1): 75 % lines and 60 % branches in `domain` + `application`. The RC gate is #298.

### radio-app
- CU-17 (#294, #308): the reminder lead time accepts a positive whole number of hours (`48` is saved as `PT48H`) as well as an ISO 8601 duration (`PT48H`, `PT30M`); the field explains both formats, and a rejected value shows its message next to *Save* until the field is edited.

### radio-feedback
- Tests of the getters of `FeedbackSurvey` and `FeedbackIncident`, so `feedback.domain` meets the release-candidate coverage gate (#304, #307).

### Documentation
- D-70: plan of iteration 7, with the release candidate `1.0.0-rc.1` on 14/12 and the final release `1.0.0` on 15/12 (#294 to #304).
- [User guide](docs/user-guide.md) for the four demo roles, linked from the README: sign-in with the simulated SSO, startup, common messages and the main workflow of every use case (#297, #306).
- Iteration 6 use case diagram for the client and server parts, in PlantUML, PNG and XMI (#290).

## [0.7.0-beta.1] - 2026-12-14 — CFG-06 · Iteration 6 (Beta candidate)

Candidate for the Beta baseline. Includes patient incidents and surveys (CU-04), clinical guides and follow-up calendar (CU-05), physician metrics (CU-11), operational reports (CU-16) and global statistics (CU-22). The CFG-06 gate passed on 14 December 2026 ([#267](https://github.com/celianunez/2026-ISO2-A1.04/issues/267#issuecomment-7685883652)).

### radio-feedback
- New module (iteration 6 contracts, #249): `IFeedbackService` for CU-04 (`submitIncident`, `getMyIncidents`, `getTestsAwaitingSurvey`, `submitSurvey`), with `NewIncidentDto`, `IncidentDto`, `IncidentStatus`, `SurveyAnswersDto`, `SurveyDto`, `InvalidFeedbackException` and `SurveyAlreadyAnsweredException`; depends on `radio-scheduling`, `radio-request` and `radio-audit` (D-64). Contract and skeleton; the code is CU-04-S (#252).
- `IFeedbackService` is extended with `getMyAppointments()`, the operation of the endpoint `GET /api/feedback/appointments`: every appointment of the patient of the session, past, future and cancelled, so the page offers the same appointments that the server accepts (D-64, D-69, asked in the review of #250). The operations of #249 keep their signatures and their behaviour; the extension waits for the same review and agreement as D-69.
- CU-04-S (#252): the incidents and the satisfaction surveys of the patient of the session (health card number, D-44). `submitIncident` stores an incident `OPEN` with its description (mandatory, at most 1,000 characters after trimming) and, optionally, one of the appointments of the patient (any status, past or future); an appointment that does not exist and one of another patient get the same answer, a 400 on the field `appointmentId`, so the existence of another patient's appointment is not revealed (E1). The ownership of the appointment is checked with the unaudited lookup of `radio-scheduling` (`findAppointmentOwnership`, D-69, as D-67 for the requests), so a denied access leaves no successful `READ` of the appointment of the other patient; the access allowed and the access denied are audited by this module (D-10). `getMyIncidents` returns the incidents of the patient, newest first. `getTestsAwaitingSurvey` returns the completed tests of the patient (`PERFORMED` or `REPORTED`) whose survey is not answered yet, newest first. `submitSurvey` stores the three ratings (1 to 5) and the optional comment of a completed test of the patient: there is one survey per test (a second answer is a 409), a test of another patient is denied (403) and a test that is not completed is rejected (400 on the field `requestId`). Patient role only (D-09); every incident and survey written or read is audited (D-10), the denied accesses as failures. Tables `feedback_incidents` and `feedback_surveys`; endpoints `GET` and `POST /api/feedback/incidents`, `GET /api/feedback/tests-awaiting-survey`, `GET /api/feedback/appointments` and `POST /api/feedback/surveys/{requestId}`.

### radio-metrics
- CU-16-S (#261) adds admissions-only operational reports and CSV downloads with daily room capacity, average wait, cancellation rate and separate audit entries.
- New module (iteration 6 contracts, #249): `IMetricsService`, the one metrics engine of CU-11, CU-16 and CU-22 (D-11): `physicianMetrics`, `operationalReport`, `globalStatistics`, `exportOperationalReport` and `exportGlobalStatistics` (CSV), with their period, filter, result and export types and `InvalidMetricsFilterException`; read-only queries on the other modules' tables, depends only on `radio-audit` (D-63, D-66). Contract and skeleton; the code is CU-11-S (#258), CU-16-S (#261) and CU-22-S (#264).
- CU-22-S (#264): `globalStatistics` counts, for a period of at most 366 days, the active users (distinct user ids with an audit entry recorded with a role, successful or failed; `anonymous` and the `system` timer excluded, D-66), the requests prescribed, the appointments booked and the tests performed, with the breakdown by test type and by role; totals are the sums of the breakdown (A1). `exportGlobalStatistics` returns the same figures as a CSV in long format (UTF-8, one header row) through `GET /api/metrics/global/export`, and `GET /api/metrics/global` returns the JSON; administrators only, every read audited (D-10) with the resource `metrics/global/<from>/<to>` for the consultation and `metrics/global/export/<from>/<to>` for the download.
- CU-11-S (#258): the metrics engine. `MetricsQueries` holds the shared read-only `SELECT`s (performed requests with their first execution, follow-up dates, priority levels in force) and `MetricsService` implements `physicianMetrics` for the physician of the session (D-47): average wait from prescription to performance by priority level, tests by room or equipment and modality, and follow-up dates performed on time (up to 7 days after the planned date; a date of an active series that the timer has not generated yet counts as late once its 7 days are over, D-60, and the dates a suspended series never generated do not count). A period is checked by `PeriodBounds` (both days included, Europe/Madrid, at most 366 days, 400 on the field). Each consultation is audited (`READ`, `metrics/physician/<from>/<to>`). The other four operations already check their role and wait for CU-16-S and CU-22-S. Endpoint `GET /api/metrics/physician?from=&to=` (by default the last 30 days).

### radio-scheduling
- `ISchedulingService` adds `findAppointmentOwnership(appointmentId)`: the id, the patient and the status of an appointment, not audited, for the access checks of the other modules; and `getPatientAppointmentsInAnyStatus(patientId)`: every appointment of the patient, past, future and cancelled, newest first, audited (D-69, asked in the review of #282).

### radio-catalogue
- CU-05-S (#255): the clinical guides of a test type (`ICatalogueService.getGuides`) are now demo/seed content, without real medical content: demo guides for `RX-THORAX`, `US-ABD`, `CT-HEAD` and `MR-KNEE`, and an empty list for a known test type without guides, an unknown code or a malformed code. The endpoint `GET /api/catalogue/test-types/{code}/guides` is unchanged (D-65).

### radio-report
- Check request ownership before reporting operations without recording a full request read (D-67, #241).

### radio-request
- `IRequestService` adds `getFollowUpCalendar()` for CU-05, the active follow-up series of the patient of the session, with `FollowUpCalendarEntryDto`, as a default method until CU-05-S (#255) (D-57, D-65; iteration 6 contracts, #249).
- `IRequestService.findOwnership(requestId)`: the patient, physician and status of a request, not audited, for the access checks of other modules; `findById` audits a read by the patient of the request with the `PATIENT` role. `radio-image` checks the access with it, so a denied access no longer leaves a successful `READ` (D-67, #241).
- CU-05-S (#255): `getFollowUpCalendar()` implemented: the `ACTIVE` follow-up series of the patient of the session, oldest first, each with the planned dates still to come and the request already generated for the dates that came (D-51). Only the patient role (D-09); every series returned is audited (D-10). Endpoint `GET /api/requests/follow-up/calendar`.

### radio-app
- CU-04-C (#251): `static/cu-04/` *Incidents and surveys* for patients (menu entry): the form of an incident (what happened and, optionally, one of their appointments, the past, the future and the cancelled ones, the same ones the server accepts, D-64), the list of their incidents with their status, and the survey of every completed test without an answer (three ratings and an optional comment); the messages of the server, a 403 hides the page, the form stays hidden until the server has confirmed the patient role of the session, and a write that the server has confirmed is announced as saved even when the list cannot be refreshed (so it is not sent twice); `?demo=patient` runs it without a server. UI tests with `node --test` against a stub.
- CU-16-C (#260) adds the operational report page for admissions with date, test type and priority filters, room occupancy, wait and cancellation figures and CSV download.
- CU-22-C (#263): `static/cu-22/` *Global statistics* for administrators (menu entry): a period of up to 366 days (the last 30 days when the page opens), the totals of active users, requests, appointments and performed tests, the breakdown by test type and by role, and an *Export CSV* link that downloads the same figures; empty periods and the messages of the server, a 403 hides the page; `?demo=admin` runs it without a server. UI tests with `node --test` against a stub.
- CU-05-C (#254): `static/cu-05/` *Guides and follow-ups* for patients (menu entry): the follow-up calendar of the session (each active series with the test type and its planned dates still to come, marking the ones whose request already exists) and the clinical guides of a test type chosen from the catalogue or from the calendar; empty states and the messages of the server, a 403 hides the page; `?demo=patient` runs it without a server. UI tests with `node --test` against a stub.
- CU-11-C (#257): `static/cu-11/` *My metrics* for physicians (menu entry): a period of up to 366 days (when the page opens, the server chooses the last 30 days in Europe/Madrid and the page fills the fields with it), the average wait by priority level, the tests performed by room or equipment and modality, and the follow-up compliance (due dates, performed on time, percentage); a missing average or percentage shows "–", an empty period says so (A1), the messages of the server are shown, a 403 hides the page and any other failure of the first load keeps the form to retry. The page sends only the period: the server takes the physician from the session (D-47). `?demo=physician` runs it without a server. UI tests with `node --test` against a stub.

### radio-execution
- Check request ownership for execution and incident operations and patient execution-date reads without auditing a full request read (D-67, #241).

### Documentation
- D-62: calendar of iterations 6 (13/12) and 7 (14/12); the delivery stays on 15/12.
- D-63 to D-66 (iteration 6 contracts); architecture proposal v1.4, §4.5 (#249).
- D-67: the ownership lookup of a request and the role of the reads of the patient (#241).
- Architecture proposal v1.5, the Beta baseline: real REST paths, `IRequestService.cancel` out of scope for `1.0.0` (D-68), dependency table checked again against the POMs (#265).
- Architecture proposal v1.6, the Beta candidate: C10 and C11 implemented with their REST paths, D-69 in §4.1 and §4.5 (`ISchedulingService.findAppointmentOwnership`, `getPatientAppointmentsInAnyStatus`, `IFeedbackService.getMyAppointments`), dependency table checked again on the develop commit with CU-04 and CU-16 (#265).
- D-69: the ownership lookup of an appointment and the complete list of the appointments of the patient (asked in the review of #282).
- [Database restore runbook](docs/testing/restore-rehearsal.md) for the demo H2 database (#268).
- [Beta deployment guide](docs/releases/DEPLOY-0.7.0-beta.1.md) for CFG-06, including the build, smoke checks and rollback.
- CU-16 specification review and analysis and design diagrams (#281).

## [0.6.0] - 2026-12-12 — CFG-05 · Iteration 5 (internal)

Internal configuration of iteration 5 (Construction, D-40), on top of CFG-04. Five use cases, each with its client and server parts: periodic follow-up series with a daily timer (CU-07), the physician's requests with a read-only agenda (CU-08), the patient's test history and signed reports (CU-03), daily worklists with reassignment (CU-14), and waiting lists with justified priority changes and freed-slot proposals (CU-15). No new modules: `radio-request`, `radio-scheduling`, `radio-report`, `radio-execution`, `radio-jobs` and `radio-app` change. Known open defect: #241, a denied read of a request is also audited as a successful `READ`, planned for CFG-06.

### radio-request
- `IRequestService` adds the follow-up series of CU-07 (`createFollowUpSeries`, `modifySeries`, `suspendSeries`, `findMySeries`, `generateDueFollowUps`; D-51), with `NewFollowUpSeriesDto`, `FollowUpChangeDto`, `FollowUpSeriesDto`, `PlannedFollowUpDto` and `SeriesStatus`, as default methods until CU-07-S (D-57); and `changePriority` for CU-15, implemented, with the priority changes and their justification kept in `request_priority_changes` and audited (D-54) (iteration 5 contracts, #194).
- `IRequestService.findMyRequestsAsPatient()` for CU-03: the requests of the patient of the session, whoever prescribed them, patient role only and audited (D-59, #209).
- CU-07-S (#197): follow-up series. `FollowUpService` orders a series (a test type suitable for follow-up, a positive ISO period, a first date from today, exactly one of repetitions or end date, at most 52 dates), creates at once the requests already due (D-51), modifies the dates to come from the last generated one, suspends, lists the series of the physician, and `generateDueFollowUps()` creates the due requests once and only once (one transaction per series, a failure retried on the next run, actor `system` in the audit, D-60). Tables `follow_up_series` and `follow_up_occurrences`; endpoints `POST`/`GET /api/requests/series`, `PUT /api/requests/series/{id}` and `POST /api/requests/series/{id}/suspend`.
- CU-08-S (#200): `find` rejects a priority filter that is not a configured level with `InvalidRequestException` on `priority` (400), matched ignoring case (E1, D-61).

### radio-scheduling
- `ISchedulingService` adds `getDailyWorklist` and `reassign` for CU-14 (optional professional of an appointment, D-52), and `getWaitingList` and `getFreedSlotProposals` for CU-15 (proposals computed on demand, D-53), with `WorklistFilter`, `WorklistEntryDto`, `ReassignmentDto`, `WaitingRequestDto` and `FreedSlotProposalDto`, as default methods until CU-14-S and CU-15-S (D-57) (iteration 5 contracts, #194).
- CU-14-S (#203): `DailyWorklistService` returns the appointments of a day in hospital time in `startsAt` order, cancelled ones included with their status (A2), filtered by room or equipment and professional (D-52), and audits every read (D-10); `reassign` moves an appointment to another compatible room (opening hours and overlap checked, the booking window is not repeated) or assigns its professional, rejects cancelled or already started appointments, keeps the booking locks of D-50 and, on a room change, notifies the patient, auditing every change. The optional professional is a new nullable field of `Appointment`; `WorklistController` exposes `GET /api/worklists/daily` and `POST /api/worklists/{id}/reassign` to admissions only, and `SchedulingFacade` overrides both contract methods with the role check.
- CU-15-S (#206): add the admissions waiting list with waiting days, priority changes with justification, and proposals for free slots from future cancellations.
- CU-08-S (#200): `PhysicianRequestsService` and `GET /api/appointments/physician/requests` (physicians only) list the requests of the physician of the session with their filters (D-55) and the room and time of the current appointment of each scheduled one, every read audited (D-10); physicians can now consult the free slots (`findFreeSlots`, `GET /api/appointments/slots`) but not book (D-61).

### radio-report
- CU-03-S (#209): expose the session patient's performed test history and latest signed reports, with inclusive filters, audited reads and ownership checks.
- `IReportService` adds `getPatientHistory` and `getPatientReport` for CU-03 (only signed versions, patient of the session, D-56), with `HistoryFilter`, `PatientTestDto`, `ReportAvailability` and `InvalidHistoryFilterException`, as default methods until CU-03-S (D-57) (iteration 5 contracts, #194).

### radio-execution
- `IExecutionService` adds `getPerformedOnForPatient` for CU-03: the day a test of the patient of the session was performed, only for their own requests and audited (D-58), implemented in `ExecutionService` (iteration 5 contracts, #194).

### radio-jobs
- CU-07 (#195, HU-07-T2): `FollowUpJob` calls `generateDueFollowUps()` every day at `radio.jobs.follow-ups.cron` (default `0 5 0 * * *`, Europe/Madrid) and once when the application is ready, so the dates that came while it was stopped are created at once; the generation is idempotent (D-51). A failed run is logged and never stops the timer (E5). `radio.jobs.enabled=false` switches both runs off.

### radio-app
- CU-03-C (#208): add **My tests** to the patient menu, with date and test-type filters, pending and available report states, and a read-only view of the latest signed report.
- CU-07-C (#196): `static/cu-07/` *Follow-up tests* for physicians (menu entry): order a series with only the test types suitable for follow-up, every N weeks or months from a first date, a number of tests or an end date; the list of the physician's series with their planned dates and requests, suspend (A1) and change the recurrence (A2); the page checks the fields and shows the messages of the server; `?demo=physician` runs it without a server.
- CU-14-C (#202): daily worklist page (`static/cu-14/`) for admissions: a day with optional room or equipment and professional filters, appointments grouped by room and professional in time order, cancelled ones visible with their status and *Refresh*; each row can be reassigned to another room or professional after a confirmation, the server message is shown on rejection, and the menu entry is hidden from the other roles. UI tests with `node --test` against a stub.
- CU-15-C (#205): waiting list, priority changes with justification, and freed-slot proposals for Admissions.
- CU-08-C (#199): *My requests* page (`static/cu-08/`) for physicians: their requests, newest first, filtered by patient, priority and status, with the date and room of the appointment of each scheduled one, and the free slots of a test type in a period, read only (booking stays in CU-13). Server errors are shown with the page kept; a 403 hides it.

### Documentation
- D-51 to D-58 (iteration 5 contracts); architecture proposal v1.2, §4.4 (#194).
- D-59: the requests of the patient of the session for CU-03 (#209).
- D-61: CU-08-S joins the requests and their appointments in `radio-scheduling`, and the agenda is read only for physicians (#200).

## [0.5.0] - 2026-12-07 — CFG-04 · Iteration 4 (internal)

Internal configuration of iteration 4 (Construction, D-40), on top of CFG-03. Four new modules, `radio-execution`, `radio-report`, `radio-image` and `radio-pacs-adapter`, give the physician the path *perform → report → view images*: record the execution of a test and its incidents (CU-10), write, review and sign versioned diagnostic reports (CU-09), open the DICOM viewer from the report (CU-25) and the simulated RIS/PACS integration with its status page for administrators (CU-24). Fixes #157 and #159, open in CFG-03. No known open defects.

### radio-pacs-adapter
- New module (iteration 4): `pom.xml` and packages. `IPacsGateway` contract (`findStudies`, `getViewerUrl` with an empty result for an unknown study UID, `getStatus`), `PacsStudyDto`, `PacsStatusDto`, `PacsFailureDto`, `PacsUnavailableException` (#167).
- CU-24-S (#170): `SimulatedPacsGateway` (fictitious studies per request, viewer URL per study, modes `up` / `unavailable` / `timeout` / `error` via `radio.pacs.simulator.mode` plus the legacy `radio.pacs.simulator.down`), failure log with `lastCheck`, `GET /api/pacs/status` for administrators only, contract test of `IPacsGateway` and simulator, property and web tests (401 / 403).

### radio-image
- New module (iteration 4): `pom.xml` and packages. `IImageService` contract (`openViewer`: `AVAILABLE` with the studies and their viewer URLs, `NO_IMAGES` or `PACS_UNAVAILABLE`, never an exception to the UI), `ImageViewerDto`, `ViewerStudyDto`, `ViewerStatus` (#167).
- CU-25-S: `ImageService` implements `IImageService` (only the assigned physician of a performed or reported request, D-47; every access audited as a `READ`, a denied one as a failure; the PACS through `IPacsGateway`, whose failure or absence is `PACS_UNAVAILABLE`, never an error); `ImageController` with `GET /api/images/viewer/{requestId}` (physicians) (#176).

### radio-execution
- New module (iteration 4): `pom.xml` and packages. `IExecutionService` contract (`registerExecution` by appointment, one per appointment, `registerIncident`, `getExecution` by request), `ExecutionData`, `ExecutionDto`, `IncidentData`, `IncidentDto`, `IncidentType`, `ExecutionRejectedException`, `InvalidExecutionException` (#167).
- CU-10-S (#173): `ExecutionService` records the execution of an appointment, marks the request performed and audits it in one transaction (one execution per appointment, also under concurrent submissions: `ALREADY_RECORDED`), appends audited incidents without changing the status, and returns the execution of a request to its physician (D-47), also once reported. REST `/api/executions` for physicians: `GET /scheduled` (queue), `POST /appointments/{id}`, `POST /{id}/incidents`, `GET /by-request/{id}` (204 without execution); rejections carry `reason` and invalid data `field`. The appointment is read with the lock of D-50, so a move of CU-26 and the recording run one after the other (`ExecutionRescheduleIT`).

### radio-report
- CU-09-S (#179): save and sign versioned reports, gate access by prescribing physician, and record the signature, request transition and notice in one transaction.
- New module (iteration 4): `pom.xml` and packages. `IReportService` contract (`getReport` and `getVersions` by request, `saveDraft` with a new revision on every save, `sign(reportId, draftId, expectedRevision)`), `ReportContent`, `ReportDto`, `ReportStatus`, `ReportRejectedException` (#167).

### radio-request
- `IRequestService` adds `markPerformed` (`SCHEDULED → PERFORMED`, CU-10) and `markReported` (`PERFORMED → REPORTED`, first signature of CU-09), implemented and audited in the transaction of the caller (iteration 4 contracts, #167).

### radio-scheduling
- `ISchedulingService` adds the read-only lookups `findCurrentAppointmentByRequestId` and `findAppointmentById` for CU-10 (D-49), implemented by `AppointmentLookupService` and audited (#167).
- `ISchedulingService` adds `findAppointmentForUpdate` (D-50): the appointment with its row locked until the end of the transaction of the caller, the same lock as the moves and cancellations of CU-26 and CU-01; used by CU-10-S so an appointment that admissions is moving cannot be recorded as performed (#186).

### radio-app
- CU-09-C (#178): add the physician menu entry, report editor, version history, draft signing and DICOM viewer access.
- CU-25-C (#175): `static/cu-25/cu-25.js` opens the DICOM viewer from the report page of CU-09: the physician chooses among several studies, and gets a clear message for no images, PACS unavailable, another physician's request (403) or an unknown one (404); only http(s) viewer addresses are linked, and the report text is never touched.
- CU-01-C (#157): ask for an optional reason only for a change request; patient cancellation still requires confirmation.
- CU-10-C (#172): add the physician menu entry, execution and incident forms, and lookup of recorded executions.
- CU-24-C (#169): RIS/PACS integration status page (`static/cu-24/`) for administrators (connection state, last check, latest failures), mirroring the HCE status page of CU-21; menu entry and UI tests with `node --test`.

### Build
- Parent POM and `radio-app`: modules `radio-pacs-adapter`, `radio-image`, `radio-execution` and `radio-report` (iteration 4 contracts, #167).

### Documentation
- Document CU-09 in `docs/diagrams/iter04/cu-09.puml` (with PNG): analysis (robustness, D-33), sequence of the server (worklist, report with its execution, draft save and signature under the report lock, signature, request transition, notice and audit in one transaction; A1–A3, E1, E5) and design classes of `radio-report`, as merged in #185 and #181 (#177).
- Document CU-10 in `docs/diagrams/iter04/cu-10.puml` (with PNG): analysis (robustness, D-33), sequence of the server (queue, recording with the appointment lock of D-50 and the unique appointment, incidents, lookup; main flow, A1–A3, E1–E4) and design classes of `radio-execution`, as merged in #186 and #180 (#171).
- D-47 (the assigned physician of a request is the one who prescribed it), D-48 (dependencies of the modules of iteration 4) and D-49 (appointment lookups of `ISchedulingService`); architecture proposal v1.1 (§3, §4.3, §5, §8) and `CONTEXT.md` §3 updated (#167).
- Architecture proposal: diagram caption, package rule without hyphens, number of modules in §2 and §7, and the D-46 note of CU-02-S (#159).

## [0.4.0-alpha.2] - 2026-12-04 — CFG-03 · Alpha 2

Second alpha and architecture baseline (D-16): appointment booking without overlaps (CU-13), reschedule, cancellation and change requests by admissions (CU-26), patient self-service (CU-01) and notifications and reminders (CU-02), so the core path *prescribe → book → notify* works end to end through `radio-app`, on top of CFG-02. The `api` contracts of the 11 modules are frozen (architecture proposal v1.0, #143). Known open defects, fixed in CFG-04: #157 (minor, the cancellation reason of the patient is not kept) and #159 (trivial, wording of the architecture baseline).

### radio-app
- CU-02-C (#141): page `cu-02/` with the inbox of the patient, newest first, read from `GET /api/notifications` (#146) for the user of the session; menu entry *My notifications* for patients. Demo mode `?demo=patient`. If the first load of the inbox fails (for example 503), the inbox stays on screen so *Refresh* can try again.
- CU-26-C (#138): page `cu-26/` *Agenda and change requests* for admissions: the queue of pending change requests with *Accept change* or *Reject* with an answer for the patient, and the appointments of a patient with *Reschedule* or *Cancel* with an optional reason. *Reschedule* and *Accept change* open a slot picker that searches the free slots of the test type in a period (`GET /api/appointments/slots` of CU-13, #151) and asks for confirmation before moving. Uses the endpoints of #139. Demo mode `?demo=admissions`. While a search or a move is on the way the picker cannot be opened for another item or closed, so the free slots and the move stay with their appointment; rejecting a change also refreshes the appointments on screen, and the time of a change request is shown in hospital time (review of #154); the picker closes when its change request or appointment leaves the lists, and if the first load of the queue fails the agenda stays on screen so *Refresh* can try again.
- CU-01: add My appointments for patients to view, confirm, cancel and request changes to their future appointments.
- CU-13-C (#132): add Assign appointments to the admissions menu so staff can select a pending request, search compatible free slots and book a slot.
- CU-13-C (#132): keep successful bookings confirmed when slot details are absent from the response and let the login redirect handle expired sessions.

### radio-scheduling
- CU-13-S (#133): register the shared scheduling service for booking, patient appointments and admissions changes.
- CU-01: let patients list, confirm, cancel and request changes to their future appointments.
- CU-01-S (#162): cover unknown appointments and missing sessions in the patient appointment API tests.
- CU-13: persist booked appointments and check overlapping slots in the same room.
- CU-13: let admissions search available slots and book a pending request, with booking audit, notification and a pending reminder recorded in the same transaction.
- CU-26-S (#139), first part: admissions reads the appointments of any patient and the pending change requests (oldest first), rejects a change request with an answer for the patient, and cancels an appointment without the patient's deadline (slot freed, pending change closed, `markUnscheduled`, reminder cancelled, patient notified). Endpoints under `/api/appointments/admissions`, role `ADMISSIONS`. Rescheduling and accepting a change wait for the booking rules of CU-13-S.
- CU-26-S (#139), second part: admissions reschedules an appointment and accepts a change request with the booking rules of CU-13 (`BookingRules`: same locks on the request and the room, overlap excluding the appointment itself). The appointment is booked again, a pending change is closed or accepted, the reminder is replaced and the patient is notified. Endpoints `POST /api/appointments/admissions/{id}/reschedule` and `POST /api/appointments/admissions/change-requests/{id}/accept`. Before taking the locks a move reads only identifiers, so a move that waits for a cancellation or a decision on the same appointment or change request sees its result and answers `CANCELLED_APPOINTMENT` / `CHANGE_NOT_PENDING` instead of an optimistic locking error (review of #153). Rejecting a change request locks its appointment first, the same order as every other operation on the appointment, so a rejection and a cancellation (by admissions or the patient) or a reschedule of the same appointment run one after the other.
- Document CU-26 in `docs/diagrams/iter03/cu-26.puml` (with PNG): analysis (robustness, D-33), sequence of the server (reschedule and accept with the locks and checks of `BookingRules`, reject, cancel; main flow, A1–A3, E1–E3) and design classes of `radio-scheduling`, as implemented in #153 and its second part (#137, #139).

### radio-notification
- CU-02-S (#142): implementation of `INotificationService`. Inbox messages and one pending reminder per appointment (a second `scheduleReminder` replaces it), due at the start minus the reminder lead time of CU-17; the reminder text has the name, room and preparation of the test type (CU-23). `sendDueReminders` writes the due reminders to the inbox and delivers every pending message through the email channel stub (P-06), which keeps a failed delivery pending for the next run (`radio.notification.email.down=true` simulates the failure). A late booking is reminded on the next run; a reminder whose appointment has already started expires. `GET /api/notifications`: patients only, their own inbox, every read audited (D-10). Depends on `radio-audit` (D-46).
- Document CU-02 in `docs/diagrams/iter03/cu-02.puml` (with PNG): analysis (robustness, D-33), sequence (messages and reminders in the caller's transaction, the timer, the inbox; main flow, A1, E1, E2) and design classes of `radio-notification`, as merged in #146 (#141, #142).

### radio-jobs
- CU-02-S (#142): `ReminderJob` calls `sendDueReminders()` every `radio.jobs.reminders.interval` (default `PT1M`); a failed run never stops the timer. `JobsSchedulingConfig` enables `@Scheduled` in this module (`radio.jobs.enabled=false` switches it off).

### Build
- Release `0.4.0-alpha.2`: version without `SNAPSHOT` in the 14 POMs; coverage thresholds of `domain` + `application` raised to `0.60` (lines) and `0.45` (branches), the gate of Alpha 2 (`sqa-plan.md` §5.2.1, D-17).

### Documentation
- Architecture proposal v1.0, the architecture baseline of Alpha 2 (#143): components, real `api` interfaces and the real dependency table of the 13 Maven modules on `develop` (11 components, `radio-common` and `radio-app`), and the `web` package; the `api` contracts of CFG-03 are frozen (§4.1, D-26). `CONTEXT.md` §3 points to it.
- D-46: `radio-notification` depends on `radio-audit` (the reads of the inbox are audited, D-10), added by CU-02-S (#146); dependency tables of `CONTEXT.md` §3 and of the architecture proposal §5 updated (#143).
- `docs/releases/DEPLOY-0.4.0-alpha.2.md`: contents, dependencies, deployment with the `demo` profile and rollback of this configuration.

## [0.3.0-alpha.1] - 2026-12-02 — CFG-02 · Alpha 1

First alpha (D-16): patient data from HCE and admissions (CU-21, CU-12) and the prescription of a test (CU-06), end to end through `radio-app`, on top of the cross-cutting base of CFG-01. It also contains the iteration 3 contracts (#116), which CU-06-S uses: `radio-notification`, `radio-scheduling` and `radio-jobs` have only their `api` (no implementation) in this configuration. Quality gate: [Gate of CFG-02](https://github.com/celianunez/2026-ISO2-A1.04/wiki/08%29-Quality-Report#gate-of-cfg-02--030-alpha1--alpha-1). Open defects: none.

### radio-notification
- New module (iteration 3, `api` only in this configuration): `pom.xml` and packages. `INotificationService` contract (`notify`, `scheduleReminder`, `cancelReminder`, `sendDueReminders`, `getInbox`), `NotificationDto`, `NotificationType`; rows written in the transaction of the caller and delivered later by `radio-jobs` (D-43).

### radio-scheduling
- New module (iteration 3, `api` only in this configuration): `pom.xml` and packages. `ISchedulingService` contract for CU-13, CU-01 and CU-26 (`findFreeSlots`, `book`, `getPatientAppointments`, `confirm`, `cancel`, `requestChange`, `reschedule`, `getPendingChangeRequests`, `acceptChange`, `rejectChange`), `SlotDto`, `AppointmentDto`, `AppointmentStatus`, `ChangeRequestDto`, `ChangeRequestStatus`, `InvalidSlotSearchException`, `BookingRejectedException`, `AppointmentChangeRejectedException`. After the review of #116: bookings serialised per room and per request (a lost race is `SLOT_TAKEN` / `REQUEST_NOT_PENDING`), candidate slots every test duration from each opening time, `cancel(appointmentId, reason)`, a pending change request closed when its appointment is cancelled or moved (`ChangeRequestStatus.CLOSED`), `ChangeRequestDto` with the test type and the current slot, `Optional` reason and answer.

### radio-jobs
- New module (iteration 3, `api` only in this configuration): `pom.xml` and packages (timer of CU-02; it provides no interface).

### radio-auth
- Load dev/demo seed data during singleton initialization so logins do not fail with `no_role` immediately after startup (#97).
- Contract test of `IAuthenticationService`: `AuthenticationServiceContractTest` with the SSO simulator, the roles of CU-18 and the audit log on H2 (login with roles, invalid token, no role or inactive user, SSO unreachable, current user, logout; every attempt audited) (O4 of the CFG-01 gate, #101).

### radio-catalogue
- Load dev/demo catalogue seed data during singleton initialization so the initial test types are available before accepting requests (#97).

### radio-sso-adapter
- Add `up`, `unavailable`, `timeout` and `error` simulator modes; keep `radio.sso.simulator.down=true` as an alias for `unavailable` (#119).
- Contract test of `ISsoGateway`: `SsoGatewayContractTest` depends only on the `api`, so a real adapter can reuse it; `SimulatedSsoGatewayContractTest` runs it against the simulator (O4 of the CFG-01 gate, #101).

### radio-configuration
- Add HTTP authorization and audit tests for configuration updates and a persistence-backed `IConfigurationService` contract test (#99, #100).
- Load dev/demo configuration seed data during singleton initialization so default parameters are available before accepting requests (#97).

### radio-hce-adapter
- New module (iteration 2): `pom.xml` and packages. `IHceGateway` contract (`findPatient`, `getStatus`), `HcePatientDto`, `HceStatusDto`, `IntegrationFailureDto`, `HceUnavailableException` (#65).
- CU-21-S: `SimulatedHceGateway` with fictitious patients and failure mode (`radio.hce.simulator.down`), in-memory latest failures, `GET /api/hce/status` for administrators, and contract/unit/web tests (#68).
- Add `up`, `unavailable`, `timeout` and `error` simulator modes; keep `radio.hce.simulator.down=true` as an alias for `unavailable` (#118).
- CU-21-C: integration status page in `radio-app/static/cu-21/` (administrator only), showing connection state and latest failures via `js/api.js`, with client tests (#67).

### radio-patient
- New module (iteration 2): `pom.xml` and packages. `IPatientService` contract (`lookUp` with the outcomes `LOCAL_MATCH`, `HCE_MATCH`, `NOT_FOUND`, `HCE_UNAVAILABLE`; `register`, `update`, `deactivate`, `findById`, `search`), `PatientDto`, `PatientDataDto`, `Sex`, `PatientSearchCriteria`, `PatientLookupDto`, `LookupOutcome`, `DuplicatePatientException`, `InvalidPatientException` (#65).
- CU-12-S: patient lookup with HCE fallback, registration, updates and logical deactivation, with admissions authorization and audit entries (#71).
- CU-12-C: patients page in `radio-app/static/cu-12/` (admissions only): lookup by identifier, registration prefilled from HCE or by hand when HCE is unavailable, editing, logical deactivation with confirmation and search of the local records, via `js/api.js`, with client tests (#70).
- Contract test of `IPatientService`: `PatientServiceContractTest` with the real service, the audit log and the HCE simulator on H2 (the four outcomes of `lookUp`, registration, update, logical deactivation, `findById`, `search`, permissions and audit), plus `PatientServiceHceDownContractTest` with the simulator down (B1 of the Alpha 1 gate, #125).

### radio-request
- New module (iteration 2): `pom.xml` and packages. `IRequestService` contract (`create`, `find`, `getPendingForScheduling`), `NewRequestDto`, `RequestDto`, `RequestFilter`, `RequestStatus`, `InvalidRequestException` (#65).
- CU-06 analysis diagram (`docs/diagrams/iter02/cu-06.puml`, block `cu-06-analysis`) (#72).
- CU-06 design diagrams in `docs/diagrams/iter02/cu-06.puml`: sequence of the client and the server (main flow, A1, E1–E3; block `cu-06-sequence`) and design classes (block `cu-06-classes`), as merged in #123 and #124 (B3 of the Alpha 1 gate, #72). The analysis diagram now shows that the physician enters the patient identifier and the server checks the patient when the prescription is submitted.
- `IRequestService` adds `findById`, `markScheduled` and `markUnscheduled` (join the caller's transaction, audited), and `IllegalStatusTransitionException` (iteration 3 contracts, D-26).
- CU-06-S: `RequestService` implements `IRequestService` (every check of the client repeated on the server: mandatory fields, active patient, requestable test type, configured priority; creation and status changes audited in the same transaction, and one `READ` audit entry for every request returned by the lists and the internal lookup, D-10), `DiagnosticRequest` with the status machine (D-07), `RequestController` with `POST /api/requests` and `GET /api/requests` (physicians, only their own requests) and `GET /api/requests/pending` (admissions, most urgent first, then the oldest); contract test of `IRequestService` and integration test with the HCE simulator (#74).
- CU-06-C: prescription page in `radio-app/static/cu-06/` (physicians only): patient identifier, active test type of the catalogue with its safety, contrast and consent warnings, clinical indication, justification and priority level of CU-17, checked before sending and sent to `POST /api/requests` via `js/api.js`; cancel sends nothing; with client tests (#73).


### Build
- Parent POM and `radio-app`: modules `radio-hce-adapter`, `radio-patient` and `radio-request` (#65).
- Parent POM and `radio-app`: modules `radio-notification`, `radio-scheduling` and `radio-jobs` (iteration 3 contracts).
- Release `0.3.0-alpha.1`: version without `SNAPSHOT` in the 14 POMs; coverage thresholds of `domain` + `application` raised to `0.50` (lines) and `0.40` (branches), the gate of Alpha 1 (`sqa-plan.md` §5.2.1, D-17).

### Documentation
- Every configuration is released to `main` with the tags `vX.Y.Z[-label.n]` and `cfg-iter0N` (**D-40**, #102): one release procedure for internal and milestone configurations in `scm-plan.md` §4.3 and `CONTRIBUTING.md` §6.
- D-41: `radio-request` depends on `radio-configuration` (priority levels); dependency tables of `CONTEXT.md` §3 and of the architecture proposal §5 updated, and `radio-catalogue` moved to level 1 there (it depends on `radio-audit`, P-12) (#65).
- D-42 (`radio-scheduling` depends on `radio-audit`, atomic audit of bookings) and D-43 (notifications written in the transaction of the change, delivered by `radio-jobs`); dependency tables of `CONTEXT.md` §3 and of the architecture proposal §5 updated (iteration 3 contracts).
- The atomic audit decision of 29/11, recorded with the id D-40 that the release to `main` also used, becomes D-45; D-43 also covers `cancelReminder` (review of #116).
- `scm-plan.md` v1.4: row CFG-02 of §3.1.4 lists the three iteration 3 modules that come with their `api` only, and row CFG-03 marks them as changed (~) instead of added.
- `docs/releases/DEPLOY-0.3.0-alpha.1.md`: contents, dependencies, deployment with the `demo` profile and rollback of this configuration.
- D-44: the user id of a patient is their health card number (patient identifier of CU-12); the demo patients of the SSO simulator, the `radio-auth` seed and the login page are now `DEMO-PATIENT-001` and `DEMO-PATIENT-002` (iteration 3 contracts).

## [0.2.0] - 2026-11-30 — CFG-01 · cross-cutting base (internal)

### radio-audit
- `IAuditService.MAX_RESOURCE_LENGTH` (200) in the api, so a module that writes long resources (CU-17, D-30) checks the limit before changing anything; `AuditEntry.MAX_RESOURCE_LENGTH` takes its value from it (#81, D-37).
- `IAuditService` contract (record with result, query; append-only), `AuditEntryDto`, `AuditQuery`, `AuditResult` (F-2, #39).
- Document CU-19 in `docs/diagrams/iter01/cu-19.puml`: analysis (robustness, D-33), sequence (record, query with filters, A1, client and server checks, E1, E2) and design classes of the page and `radio-audit`, with the patient filter matched by whole id (#29, #79).
- Added append-only audit log: `AuditService` implements `IAuditService` with an immutable `AuditEntry`, a repository without update or delete, and `GET /api/audit?user=&from=&to=&resource=` for administrators only (CU-19-S, #31).
- The audit log can also be filtered by action and by patient: `GET /api/audit?action=READ` (whole action, any case) and `GET /api/audit?patient=P-0001` (the whole patient id: resources `patient/P-0001` and `patient/P-0001/…`, never `patient/P-00010`; `resource` stays a prefix), `AuditQuery.action` and `AuditQuery.patientId`; the four-argument constructor of `AuditQuery` is kept, so the callers do not change (CU-19, #30, D-38).
- Test of E2 of CU-19, `AuditServiceTest.failedWriteReachesTheCallerInsteadOfContinuingSilently`: when the entry cannot be written, the error reaches the operation that triggered it, which fails instead of continuing silently; `REQUIRES_NEW` only keeps a written entry when the caller rolls back (#29).
- Retention of the audit records recorded as **D-39**: every entry is kept, at least 5 years; the application has no purge (#29).

### radio-sso-adapter
- `ISsoGateway` contract (authenticate, getCorporateIdentity), `CorporateIdentityDto`, `SsoUnavailableException`, `InvalidSsoTokenException` (F-2, #39).
- `SimulatedSsoGateway`: simulated OpenID Connect SSO (D-27) with the fictitious users agreed with CU-18 (token `token-<userId>`), `token-expired` rejected and a failure mode (`radio.sso.simulator.down=true`); contract test `SimulatedSsoGatewayTest`. `pom.xml` declares `spring-context`, which the simulator uses (CU-20-S, #34).

### radio-auth
- Document the analysis classes and the design classes/interfaces of the server login (`radio-auth`, `radio-sso-adapter`) in `docs/diagrams/iter01/cu-20-server.puml` (CU-20-S, #32, #34).
- Document the CU-18 sequence, design classes and role permissions in `docs/diagrams/iter01/cu-18.puml` (#26).
- Add the CU-18 analysis diagram with boundary, control and entity classes (#26).
- Record the CU-18 client and server acceptance evidence and proposed wiki traceability updates (#26, #27).
- `IAuthenticationService` and `IAuthorizationService` contracts, `AuthenticatedUserDto`, `AuthenticationFailedException` (F-2, #39).
- CU-18-S tests: `UserRoleControllerTest` (administrator only on every `/api/users` endpoint, 401 anonymous, 404 unknown user, 400 unknown role) and `AuthorizationServiceContractTest` (H2 + real audit log: stored and audited role changes, no-op changes not audited, search, permissions, next-session rule); `pom.xml` declares the web, JPA and security starters it uses (#28).
- Log in with the corporate SSO (CU-20-S, #34): `AuthenticationService` implements `IAuthenticationService` (identity from `ISsoGateway`, roles from `IAuthorizationService`, every attempt audited); `AuthController` with `POST /api/auth/login` (401 `invalid_token`, 403 `no_role`, 503 `sso_unavailable`), `GET /api/auth/me` and `POST /api/auth/logout`; `SecurityConfig` for the whole application: `/api/**` needs a session except the login, static client public, method security on, CSRF with the `XSRF-TOKEN` cookie and the `X-XSRF-TOKEN` header, JSON 401/403 instead of a login form, new session id and new CSRF token on login, CSRF cookie cleared on logout. Tests: `AuthenticationServiceTest`, `AuthControllerTest`, `LoginFlowIT` (simulator + roles of CU-18 on H2: physician forbidden on `/api/users`, role change effective at the next login).

### radio-configuration
- Document the CU-17 analysis classes, update sequence and design classes in `docs/diagrams/iter01/cu-17.puml` (#23).
- `IConfigurationService` contract with validity dates, `OpeningHoursDto`, `AppointmentPolicyDto`, `PriorityLevelDto`, `InvalidParameterException` (F-2, #39).
- Added versioned system parameter storage, input validation and initial domain tests for CU-17-S (#25).
- Added the dated configuration service, REST endpoints, audited parameter values and dev/demo defaults (CU-17-S, #25).

### radio-catalogue
- `ICatalogueService` contract, `TestTypeDto`, `TestTypeData`, `Modality`, `ClinicalGuideDto`, `DuplicateTestTypeException`, `InvalidTestTypeException` (F-2, #39).
- Manage the catalogue of test types: `TestType` entity with server-side validation and logical deactivation, `CatalogueService` with an audit entry per change, `CatalogueController` under `/api/catalogue/test-types` (administrators write) and fictitious seed data for `dev`/`demo` (CU-23-S, #37).
- Document the CU-23 main and exception flows, the analysis classes and the design classes of `radio-catalogue` and the `cu-23` page, in `docs/diagrams/iter01/cu-23.puml` (#35).


### radio-app (client)
- Add the administrator system parameters editor for room schedules, appointment policy, priority levels and reminder lead time, with effective dates and tests against a server stub (CU-17-C, #24).
- CU-18-C tests: show the server message for a missing account and hide the role editor when a write is forbidden (#27).
- **F-3 client shell** (#40): login page with the simulated corporate SSO (`index.html`), menu by role with logout (`app.html`), shared API client `js/api.js` (CSRF header from the `XSRF-TOKEN` cookie on POST/PUT/PATCH/DELETE, `ApiError { status, error, message }`, 401 → login, 403 → "not allowed"; logout goes to the login page also when the session had already ended), menu registry `js/menu.js`, shared styles `css/app.css` and the page convention in `static/README.md`. The CU-18 page uses `js/api.js` and appears in the administrator menu. Test: `StaticClientIT` (client files public, scripts served as JavaScript, API still needs a session).
- **CU-20-C** Log in with the corporate SSO, client (#33): `js/login.js` and `js/app.js` export `startLoginPage` and `startMenuPage` (the API comes as a parameter, so they are tested with a fake server); a double click on "Log in" sends one login. Tests (`node --test radio-app/src/test/js/`): `api.test.mjs` (CSRF header, `ApiError`, 401/403/503, unreachable server, `requireUser`, menu by role) and `cu-20.test.mjs` (login of each role, rejected logins, session already open, session ended, menu by role, logout, back button). Sequence and module diagrams in `docs/diagrams/iter01/cu-20-client.puml`.
- **CU-20 A1, enter with the SSO session** (#32): the simulated corporate SSO keeps its session in the browser (`localStorage`, `api.SSO_SESSION_KEY`), like the cookie of a real SSO. A successful login starts it; a rejected token (401) and the logout end it (single logout). The login page, without a session of the application, sends that token to the same `POST /api/auth/login` without showing the form, so the server still validates it, maps the roles and audits the login. No server or contract change. Tests: `cu-20.test.mjs` (enter with the SSO session, also after an expired session; the open session goes first; the form disabled meanwhile; rejected token, no role and SSO down) and `api.test.mjs` (session started, ended on 401 and on logout, kept on a failed logout, no or blocked storage). Diagrams `cu-20-client.puml` and `cu-20-server.puml` updated.
- **CU-23-C catalogue of test types** (#36): page `static/cu-23/` with the list of the active test types, the create/edit form (mandatory fields and code format checked before sending, `POST`/`PUT /api/catalogue/test-types/{code}`), deactivation with confirmation (`POST /{code}/deactivate`), the administrator menu entry and the server messages shown with `role="alert"`. Test: `cu-23.test.mjs` (create, missing mandatory field with no request sent, repeated code, edit keeping code and active, deactivation confirming/cancelling, 403 and 401) against a server stub; `StaticClientIT` also serves the new files.
- **CU-19-C audit log** (#30): page `static/cu-19/` for administrators with the filters of CU-19 (user, patient sent as `patient=<id>` and matched as a whole id, or another resource as a prefix, dates of the browser's time zone with the end day included, action) on `GET /api/audit`, the entries newest first (date, user, role, action, resource, result), "No entries match the filters." (A1), the start date after the end date or patient and resource together rejected on the client with no request sent, the server messages shown with `role="alert"`, and the administrator menu entry. The page only reads: the log is append-only. Test: `cu-19.test.mjs` (main flow, filters by user and dates, patient and action, patient ids sharing a prefix, A1, client checks, server 400 and 403, E1 role, consultation audited, clear filters, 401) against a server stub; `StaticClientIT` also serves the new files.
- Follow-ups of the review of #58 (#60): every card of the catalogue list goes inside an `<li>` (a `<ul>` only accepts `<li>` children, so screen readers keep the list) and the duration must be a whole number of minutes on the client too (`novalidate` does not apply `step="1"`).

### Build
- **F-1 foundation**: parent POM `sescam-parent` `0.2.0-SNAPSHOT` with the Spring Boot 3.5.16 BOM (D-04, latest 3.5.x on Maven Central), `spring-boot-maven-plugin`, `parameters=true` in the compiler and the module list of CFG-01 (`docs/plans/scm-plan.md` §3.1.4).
- `radio-common`: `Role` (with `authority()`), `UserRef`, `DomainException`, `NotFoundException`, `ForbiddenOperationException` and `CurrentUser`, which reads the user id and the roles from the `SecurityContextHolder` (D-09). Unit tests for `CurrentUser` and `Role`.
- `radio-app`: `RadioApplication` (composition root, D-19), `ApiExceptionHandler` (404 / 403 / 400 / validation → `{ "error", "message" }`), `application.yml` with the `dev`, `test` and `demo` profiles (H2 in memory, in memory and file, D-18) and `radio.adapters.mode: simulator`; `RadioApplicationIT`; `ApiExceptionHandlerTest`.
- `ArchitectureTest` (D-14) moved from `module-b` to `radio-app`, unchanged: this module depends on every other one, so it sees all the classes.
- Skeletons of `radio-auth`, `radio-sso-adapter`, `radio-audit`, `radio-configuration` and `radio-catalogue`: `pom.xml` and one `package-info.java` per package, no classes (the contracts are F-2, the code belongs to each owner).
- Surefire also runs the `*IT` integration tests, so `mvn -B verify` and the CI cover them.
- CI runs the JavaScript client tests (`node --test radio-app/src/test/js/*.test.mjs`, Node 22 LTS) after the Maven build, so a pull request that breaks the client fails CI (#75).

### Removed
- `module-a` and `module-b`, the configuration test of Iteration 0, replaced by the first real modules (CFG-01).

### Documentation
- Add the CU-12 analysis diagram for patient lookup, registration, updates and logical deactivation (#69).
- Record the CU-12 requirements review questions and acceptance examples (#69).
- Re-plan after the slippage of Elaboration: decisions D-25 to D-29 (*proposed*: compressed calendar, contracts first, resolution of P-01 to P-13, agent descriptors, team of 7 with module owners); `project-plan.md` v1.1 and `scm-plan.md` v1.1 with the new dates.
- `DECISIONS.md` v0.6 (#77): D-25 to D-29 accepted asynchronously and P-01 to P-13 resolved by D-27; new D-30 (audit of configuration changes with the new value), D-31 (initial configuration values), D-32 (cancellation until 24 h before), D-33 (robustness diagram as the analysis model of every use case), D-34 (CU-21-C is the integration status page) and D-35 (decisions and specification reviews without meetings).
- `CONTEXT.md` and `AGENTS.md`: descriptors for the AI agents of every member (D-28).
- `DECISIONS.md` v0.7: D-36, the reviewers of pull requests and specifications are Carlos, Pablo and David, never the author (replaces who reviews in D-26 and D-29); `AGENTS.md`, `CONTEXT.md`, `CONTRIBUTING.md`, `static/README.md` and the three plans (v1.2) aligned.


## [0.1.0] - 2026-11-10 — CFG-00 · functional baseline

### Build
- Parent POM `sescam-parent` with Java 17, JUnit 5, JaCoCo report and coverage check (thresholds per release, D-17) and `maven-enforcer` (Java ≥ 17, Maven ≥ 3.8, D-14).
- `ArchitectureTest` (ArchUnit): modules use each other only through `api`, no cycles (D-03, D-05, D-14).
- CI: GitHub Actions running `mvn -B verify` and publishing Surefire and JaCoCo reports.

### module-a / module-b (configuration test)
- `Greeter` interface in `module-a` `api` and its implementation in `internal`; `module-b` uses only the interface.

### Documentation
- Development workflow, `CONTRIBUTING.md`, PR and issue templates.
- Project plan, SCM plan and SQA plan (`docs/plans/`), with the configuration map, release labels, quality gates per release, environments and rollback.
- `DECISIONS.md` (D-01…D-21), architecture proposal v0.3, quality and testing strategy, user stories spreadsheet.

[Unreleased]: https://github.com/celianunez/2026-ISO2-A1.04/compare/v1.0.0...develop
[1.0.0]: https://github.com/celianunez/2026-ISO2-A1.04/compare/v1.0.0-rc.1...v1.0.0
[1.0.0-rc.1]: https://github.com/celianunez/2026-ISO2-A1.04/compare/cfg-iter06...v1.0.0-rc.1
[0.7.0-beta.1]: https://github.com/celianunez/2026-ISO2-A1.04/compare/cfg-iter05...cfg-iter06
[0.6.0]: https://github.com/celianunez/2026-ISO2-A1.04/compare/cfg-iter04...cfg-iter05
[0.5.0]: https://github.com/celianunez/2026-ISO2-A1.04/compare/cfg-iter03...cfg-iter04
[0.4.0-alpha.2]: https://github.com/celianunez/2026-ISO2-A1.04/compare/cfg-iter02...cfg-iter03
[0.3.0-alpha.1]: https://github.com/celianunez/2026-ISO2-A1.04/compare/cfg-iter01...cfg-iter02
[0.2.0]: https://github.com/celianunez/2026-ISO2-A1.04/compare/v0.1.0...cfg-iter01
[0.1.0]: https://github.com/celianunez/2026-ISO2-A1.04/releases/tag/v0.1.0
