# SESCAM Radiodiagnostics – Architecture Proposal

| | |
|---|---|
| **Author** | Alejandro Aceña |
| **Group** | ISO II – 3A1.04 |
| **Status** | v1.6 – architecture baseline of the Beta (CFG-06 `0.7.0-beta.1`, #265): the 19 Maven modules on `develop` with the contracts of iterations 4 (#167), 5 (#194, #209) and 6 (#249, D-69) |
| **Date** | 14/12/2026 |
| **Inputs** | `user_stories.xlsx` (26 user stories, 45 use cases), Pablo's feedback on the Maven structure (02/11/2026), the code on `develop` after the iteration 3 contracts (#116) |

### History

| Version | Date | Author | Changes |
|---------|------|--------|---------|
| v0.3 | 04/11/2026 | A. Aceña | 17 component modules, one `api` per module, table of dependencies and coverage of the use cases (see *Changes since v0.2*). |
| v1.0 | 04/12/2026 | A. Aceña | Architecture baseline of Alpha 2 (#143). Sections 2–5, 7 and 8 describe the 13 Maven modules on `develop` (11 components, `radio-common` and `radio-app`): the real `api` interfaces (§4.1), the real dependency table of the module POMs (§5), `radio-common` and the `web` package. The `api` contracts of §4.1 are frozen for CFG-03: changing them needs a decision in `DECISIONS.md` (D-26). The modules that do not exist yet keep their draft interfaces (§4.2). |
| v1.1 | 06/12/2026 | A. Aceña | Iteration 4 contracts (#167): the modules `radio-pacs-adapter`, `radio-image`, `radio-execution` and `radio-report` (17 Maven modules: 15 components, `radio-common` and `radio-app`), their contracts in §4.3, the additions to `IRequestService` and `ISchedulingService` (D-49), the assigned physician (D-47) and their dependencies (D-48) in §5. Also the four fixes of #159: diagram caption, package rule, number of modules in §2 and §7. |
| v1.2 | 08/12/2026 | A. Aceña | Iteration 5 contracts (#194): the operations added to `IRequestService`, `ISchedulingService`, `IReportService` and `IExecutionService` for CU-07, CU-08, CU-14, CU-15 and CU-03 (§4.4, D-51 to D-58). No module and no dependency changes. |
| v1.3 | 10/12/2026 | A. Aceña | `IRequestService.findMyRequestsAsPatient()` for CU-03, asked in #209 (§4.4, D-59). |
| v1.4 | 12/12/2026 | D. Villanueva, A. Aceña | Iteration 6 contracts (#249): the modules `radio-feedback` and `radio-metrics` (19 Maven modules: 17 components, `radio-common` and `radio-app`), their contracts in §4.5 instead of the drafts of §4.2, `IRequestService.getFollowUpCalendar()` and their dependencies in §5 and §7 (D-63 to D-66). The review for the Beta baseline is #265. |
| v1.5 | 13/12/2026 | A. Aceña | Beta baseline (#265): §3 with the real REST paths and the modules of iterations 4 and 5 implemented, `radio-jobs` with `FollowUpJob`; §4.1 *Used by* of `IRequestService`; §4.2 `IRequestService.cancel` out of scope for `1.0.0` (D-68); §4.5 `getFollowUpCalendar` and `findOwnership` implemented; CU-11 and CU-22 endpoints recorded; §5 checked again against the POMs, and `ArchitectureTest` covers the new modules. |
| v1.6 | 14/12/2026 | D. Villanueva | Beta candidate (#265), after CU-04 and CU-16 were merged: §3 C10 and C11 implemented with their REST paths; §4.1 and §4.5 the ownership lookup of an appointment and the complete list of the appointments of a patient in `ISchedulingService`, and `IFeedbackService.getMyAppointments()` (D-69, #282); §5 checked again against the POMs. |

## 1. Purpose

This version covers my second task:

- review the architecture draft,
- confirm the main components and their responsibilities,
- identify the main interfaces and dependencies,
- check that the architecture covers the user stories and use cases,
- align the components with Pablo's Maven structure,
- record the key decisions in `DECISIONS.md`.

Version 1.0 is the architecture review of Alpha 2 (#143): the proposal now describes the code on `develop` instead of the plan, and section 4.1 is the list of frozen contracts of CFG-03.

### Changes since v0.2

- **One Maven submodule per component**, as the assignment requires. There are **17 component modules** plus `radio-app`, which only starts the application and has no business logic. The components have been renumbered C1–C17 to match the modules.
- **No central API module.** Each module has its own `api`: its public interfaces, its DTOs and its REST controllers. Every interface lives in the module of the component that provides it. The old C2 "API / Controllers" component disappears.
- **No central persistence module.** Each module has its own repositories and tables. The old C17 "Persistence" component disappears.
- The **messaging adapter** (email/push) is now inside `radio-notification`, because only that module uses it and it has no user story of its own.
- **Technology:** Java 17, Spring Boot 3.5.16, JUnit 5 (Pablo's proposal).
- Permissions are checked with **Spring Security**, configured in `radio-auth`. The other modules do not need a Maven dependency on `radio-auth`, which avoids dependency cycles.
- New: a table of dependencies between modules (section 5) and the coverage of the 45 use cases (section 9).

## 2. Architectural style and technology

- **Style:** a modular monolith. There are 17 component modules, deployed together as **one Spring Boot application** (`radio-app`); all of them are on `develop` after the iteration 6 contracts (§3).
- **Inside each module:** the packages are `api` (public interfaces, DTO records and `api` exceptions — the only package other modules may import), `web` (REST controllers), `domain`, `application` and `infrastructure` (D-20, P-10). The shared kernel `radio-common` (`Role`, `UserRef`, `CurrentUser`, `DomainException` and its subclasses) may be used by every module (P-09).
- **Module communication:** modules communicate only through the other module's `api` interfaces. A module never uses another module's classes or tables directly (D-03, D-06; checked by `ArchitectureTest`, D-14).
- **External systems:** each one (SSO, HCE/admission, PACS) has its own adapter module with a **simulator**, as HU-20, HU-21 and HU-24 require. In CFG-03 only the simulators exist, and they are registered in every profile (D-08).
- **Stack:** Java 17 · Maven (multi-module) · Spring Boot 3.5.16 · JUnit 5.

## 3. Components (= Maven modules)

The parent POM has **19 Maven modules** after the iteration 6 contracts (#249): the 17 components below, `radio-common` and `radio-app` (CFG-03 had 13: 11 components; the iteration 4 contracts, #167, made them 17). The modules of iterations 4 and 6 start as a contract and a skeleton. *On `develop`*: ✅ the module exists in CFG-03; ✅ contract: its contract and skeleton exist, the code comes with its use cases. The REST paths are the ones of the controllers on `develop`; a planned path is in italics.

| ID | Maven module | Component | Responsibility | Provides | REST api | User stories | On `develop` |
|----|--------------|-----------|----------------|----------|----------|--------------|:---:|
| C1 | `radio-auth` | Identity & Access | SSO login, users, roles and permissions (matrix of 4 roles). Configures Spring Security for the whole application. | `IAuthenticationService`, `IAuthorizationService` | `/api/auth`, `/api/users` | HU-18, HU-20 | ✅ |
| C2 | `radio-configuration` | Configuration | Room schedules, appointment policies, priority levels, reminder lead time. Changes apply only from their validity date. | `IConfigurationService` | `/api/config` | HU-17 | ✅ |
| C3 | `radio-catalogue` | Test Catalogue & Guides | Test types and their attributes (modality, room/equipment, duration, preparation, contrast/consent, restrictions, follow-up suitability). Clinical guides. Logical deactivation. | `ICatalogueService` | `/api/catalogue/test-types` | HU-23, HU-05 | ✅ |
| C4 | `radio-patient` | Patients | Register, update and deactivate patients (logical deactivation, no duplicates). Gets data from HCE/admission. | `IPatientService` | `/api/patients` | HU-12, HU-21 | ✅ |
| C5 | `radio-request` | Diagnostic Requests | Prescribing tests, follow-up series, priority changes, filters, follow-up calendar. **Owns the request status.** | `IRequestService` | `/api/requests`, `/api/requests/series` (CU-07), `/api/requests/follow-up/calendar` (CU-05) | HU-06, HU-07, HU-08, HU-05, HU-15 | ✅ |
| C6 | `radio-scheduling` | Scheduling | Agenda and free slots, booking without overlaps, confirm/cancel/reschedule, change requests, daily worklists, waiting list, proposing freed slots. | `ISchedulingService` | `/api/appointments` (CU-13, CU-01, CU-26), `/api/appointments/admissions` (CU-15), `/api/appointments/physician` (CU-08), `/api/worklists` (CU-14) | HU-01, HU-13, HU-26, HU-14, HU-15, HU-08 | ✅ |
| C7 | `radio-execution` | Exam Execution | Records how the exam was performed (actual time, room/equipment, notes) and its incidents. | `IExecutionService` | `/api/executions` (CU-10) | HU-10 | ✅ |
| C8 | `radio-report` | Diagnostic Reports | Draft, edit, review and sign reports. Signed reports are versioned and never overwritten. Patient's test history. | `IReportService` | `/api/reports` (CU-09), `/api/reports/patient/history` (CU-03) | HU-09, HU-03 | ✅ |
| C9 | `radio-image` | Image Access | Opens the DICOM web viewer from the report, applies the image access policy, shows a clear message if the PACS is down. | `IImageService` | `/api/images` (CU-25) | HU-25, HU-24 | ✅ |
| C10 | `radio-feedback` | Incidents & Surveys | Patient incidents, and a satisfaction survey only once per completed test. | `IFeedbackService` | `/api/feedback/incidents`, `/api/feedback/tests-awaiting-survey`, `/api/feedback/appointments`, `/api/feedback/surveys/{requestId}` (CU-04) | HU-04 | ✅ |
| C11 | `radio-metrics` | Metrics & Statistics | One metrics engine for physician metrics (CU-11), operational reports with CSV (CU-16) and global statistics with CSV (CU-22). | `IMetricsService` | `/api/metrics/physician`, `/api/metrics/operational`, `/api/metrics/operational/export`, `/api/metrics/global`, `/api/metrics/global/export` | HU-11, HU-16, HU-22 | ✅ |
| C12 | `radio-notification` | Notifications | Notifications, reminders, preparation instructions, patient inbox. Contains the email/push channel (a stub at first). | `INotificationService` | `/api/notifications` (patient inbox, CU-02) | HU-02 | ✅ |
| C13 | `radio-audit` | Audit | Records user, date, action and resource for every access to clinical data, and lets the administrator query it. Records cannot be edited or deleted. | `IAuditService` | `/api/audit` | HU-19 | ✅ |
| C14 | `radio-jobs` | Job Scheduler | The "timer" actor: sends due reminders (`ReminderJob`, CU-02) and generates the due follow-up requests (`FollowUpJob`, CU-07, #243). | – | – | HU-02, HU-07 | ✅ |
| C15 | `radio-sso-adapter` | SSO Adapter | Connection to the corporate SSO, plus a simulator. | `ISsoGateway` | – | HU-20 | ✅ simulator |
| C16 | `radio-hce-adapter` | HCE / Admission Adapter | FHIR/HL7 connection to HCE and admission, plus a simulator. | `IHceGateway` | `/api/hce` (status page of CU-21) | HU-21 | ✅ simulator |
| C17 | `radio-pacs-adapter` | RIS/PACS Adapter | DICOM query and retrieve, plus a simulator. Images are never copied. | `IPacsGateway` | `/api/pacs` (status page of CU-24) | HU-24 | ✅ simulator |
| – | `radio-common` | *(shared kernel, not a component)* | `Role`, `UserRef`, `CurrentUser`, `DomainException`, `NotFoundException`, `ForbiddenOperationException` (P-09). Every module may use it. | – | – | – | ✅ |
| – | `radio-app` | *(not a component)* | `@SpringBootApplication`, `ApiExceptionHandler`, `application.yml` with the `dev`, `test` and `demo` profiles, `ArchitectureTest`, static web pages of the UI. Depends on every module and builds the executable jar. | – | – | – | ✅ |

## 4. Interfaces

Each interface lives in the `api` package of the module that provides it, with its DTO records and its `api` exceptions. The full contract (parameters, return values, exceptions, transactions and permissions) is the Javadoc of each interface; this section is its summary.

### 4.1 Frozen contracts of CFG-03

These are the interfaces on `develop` for Alpha 2. From CFG-03 on, changing one of them (an operation, a parameter, a DTO or an `api` exception) needs a decision in `DECISIONS.md` approved by a reviewer (D-26, D-36); an additive change is `feat(x):` and a breaking one `feat(x)!:`. *Used by* lists the modules that import it on `develop` and, in italics, the ones that will use it with the use cases of iteration 3.

| Interface | Module | Used by | Operations | `api` types (DTOs, exceptions) |
|-----------|--------|---------|------------|-------------------------------|
| `IAuthenticationService` | C1 auth | UI (`/api/auth`) | `loginWithSso(token)`, `currentUser()`, `logout()` | `AuthenticatedUserDto`, `AuthenticationFailedException` |
| `IAuthorizationService` | C1 auth | UI (`/api/users`) | `assignRole(userId, role)`, `removeRole(userId, role)`, `getRoles(userId)`, `hasPermission(userId, permission)` (the checks are done by Spring Security, D-09) | – |
| `IConfigurationService` | C2 configuration | C5, C6, C12 | `getRoomSchedule(room, date)`, `getAppointmentPolicy()`, `getPriorityLevels()`, `getReminderLeadTime()`, `updateRoomSchedule(room, schedule, validFrom)`, `updateAppointmentPolicy(policy, validFrom)`, `updatePriorityLevels(levels, validFrom)`, `updateReminderLeadTime(leadTime, validFrom)` | `AppointmentPolicyDto`, `OpeningHoursDto`, `PriorityLevelDto`, `InvalidParameterException` |
| `ICatalogueService` | C3 catalogue | C5, C6, C12 | `findTestType(code)`, `listActiveTestTypes()`, `isRequestable(code)`, `getGuides(testTypeCode)`, `create(code, data)`, `update(code, data)`, `deactivate(code)` | `TestTypeDto`, `TestTypeData`, `Modality`, `ClinicalGuideDto`, `DuplicateTestTypeException`, `InvalidTestTypeException` |
| `IPatientService` | C4 patient | C5, C6 | `lookUp(identifier)`, `register(identifier, data)`, `update(identifier, data)`, `deactivate(identifier)`, `findById(identifier)`, `search(criteria)` | `PatientDto`, `PatientDataDto`, `PatientLookupDto`, `LookupOutcome`, `PatientSearchCriteria`, `Sex`, `DuplicatePatientException`, `InvalidPatientException` |
| `IRequestService` | C5 request | C6, C7, C8, C9, C10, C14 | `create(request)`, `find(filters)`, `getPendingForScheduling()`, `findById(requestId)`, `findOwnership(requestId)` (added in D-67, §4.5), `markScheduled(requestId)`, `markUnscheduled(requestId)`. `markPerformed` and `markReported` arrive with the contracts of iteration 4 (D-26) | `NewRequestDto`, `RequestDto`, `RequestOwnershipDto`, `RequestFilter`, `RequestStatus`, `InvalidRequestException`, `IllegalStatusTransitionException` |
| `ISchedulingService` | C6 scheduling | UI (`/api/appointments`), through the services of CU-13, CU-01 and CU-26 that the shared facade implementing it delegates to (*#156*, CU-13); C7, C10 | `findFreeSlots(testTypeCode, from, to)`, `book(requestId, roomCode, startsAt)`, `getPatientAppointments(patientId)`, `getPatientAppointmentsInAnyStatus(patientId)` and `findAppointmentOwnership(appointmentId)` (added in D-69, §4.5), `confirm(appointmentId)`, `cancel(appointmentId, reason)`, `requestChange(appointmentId, reason)`, `reschedule(appointmentId, roomCode, startsAt)`, `getPendingChangeRequests()`, `acceptChange(changeRequestId, roomCode, startsAt)`, `rejectChange(changeRequestId, answer)`. Worklists (CU-14) and the waiting list (CU-15) come in iteration 5 | `SlotDto`, `AppointmentDto`, `AppointmentOwnershipDto`, `AppointmentStatus`, `ChangeRequestDto`, `ChangeRequestStatus`, `InvalidSlotSearchException`, `BookingRejectedException`, `AppointmentChangeRejectedException` |
| `INotificationService` | C12 notification | C6, C14 | `notify(patientId, type, text)`, `scheduleReminder(appointmentId, patientId, testTypeCode, startsAt)`, `cancelReminder(appointmentId)`, `sendDueReminders()`, `getInbox(patientId)` (the first three join the transaction of the caller, D-43) | `NotificationDto`, `NotificationType` |
| `IAuditService` | C13 audit | C1, C2, C3, C4, C5, C6 (D-42), C12 (D-46) | `record(user, action, resource)`, `record(user, action, resource, result)`, `recordInCurrentTransaction(user, action, resource)` (D-45), `query(filters)`; constants `MAX_RESOURCE_LENGTH` (D-37) and `ANONYMOUS_USER_ID`. There is no update or delete (D-10) | `AuditEntryDto`, `AuditQuery`, `AuditResult`, `InvalidAuditQueryException` |
| `ISsoGateway` | C15 sso-adapter | C1 | `authenticate(token)`, `getCorporateIdentity(token)` | `CorporateIdentityDto`, `InvalidSsoTokenException`, `SsoUnavailableException` |
| `IHceGateway` | C16 hce-adapter | C4 | `findPatient(identifier)`, `getStatus()` | `HcePatientDto`, `HceStatusDto`, `IntegrationFailureDto`, `HceUnavailableException` |

`radio-common` (`Role`, `UserRef`, `CurrentUser` and the domain exceptions) is used by every module and is frozen with the same rule.

### 4.2 Planned interfaces

None since the iteration 6 contracts (#249): the drafts of `IFeedbackService` and `IMetricsService` are now the contracts of §4.5, and `IRequestService.getFollowUpCalendar()` is in §4.5 too. The only planned operation left, `IRequestService.cancel`, is **out of scope for `1.0.0`** (D-68, review for the Beta baseline #265): no use case of iterations 6 and 7 needs it and no code sets a request to `CANCELLED`; the value stays in the frozen `RequestStatus` and the cancellations of the use cases are of appointments (CU-01, CU-26), which send the request back to the pending list (`markUnscheduled`). No operation is planned any more.

### 4.3 Contracts of iteration 4 (CFG-04, #167)

Added by the iteration 4 contracts; the full contract is the Javadoc of each interface. The assigned physician of a request, who alone records its execution, writes its report and opens its images, is the physician who prescribed it (D-47).

| Interface | Module | Used by | Operations | `api` types (DTOs, exceptions) |
|-----------|--------|---------|------------|-------------------------------|
| `IPacsGateway` | C17 pacs-adapter | C9 | `findStudies(requestId)` (empty list if none), `getViewerUrl(studyUid)` (`Optional`, empty for an unknown UID), `getStatus()` (never fails) | `PacsStudyDto`, `PacsStatusDto`, `PacsFailureDto`, `PacsUnavailableException` |
| `IImageService` | C9 image | UI (CU-25, from the report of CU-09) | `openViewer(requestId)` → `AVAILABLE` with the studies and their viewer URLs, `NO_IMAGES` or `PACS_UNAVAILABLE` (never an exception to the UI) | `ImageViewerDto`, `ViewerStudyDto`, `ViewerStatus` |
| `IExecutionService` | C7 execution | UI (CU-10), C8 | `registerExecution(appointmentId, data)` (one per appointment, with `markPerformed` and the audit in one transaction), `registerIncident(executionId, data)` (appended, status unchanged), `getExecution(requestId)` (also when `REPORTED`) | `ExecutionData`, `ExecutionDto`, `IncidentData`, `IncidentDto`, `IncidentType`, `ExecutionRejectedException` (reason), `InvalidExecutionException` (field) |
| `IReportService` | C8 report | UI (CU-09) | `getReport(requestId)` (current draft or last signed version; empty = no report), `getVersions(requestId)`, `saveDraft(requestId, content)` (new revision on every save), `sign(reportId, draftId, expectedRevision)` (only the reviewed revision; `markReported` on the first signature and `REPORT_AVAILABLE` notice in one transaction) | `ReportContent`, `ReportDto`, `ReportStatus`, `ReportRejectedException` (reason) |

Additions to frozen contracts of CFG-03, with no change to an existing operation: `IRequestService.markPerformed(requestId)` (`SCHEDULED → PERFORMED`, CU-10) and `markReported(requestId)` (`PERFORMED → REPORTED`, first signature of CU-09), planned since D-26; `ISchedulingService.findCurrentAppointmentByRequestId(requestId)` and `findAppointmentById(appointmentId)` (D-49, read-only, for CU-10); `ISchedulingService.findAppointmentForUpdate(appointmentId)` (D-50, the same lookup with the lock of the moves and cancellations, for the recording of CU-10).

### 4.4 Contracts of iteration 5 (CFG-05, #194)

Operations added by the iteration 5 contracts, with no new module, no new dependency and no change to an existing operation or record. Until their use case implements them, they are default methods that throw `UnsupportedOperationException` naming their server issue (D-57); `changePriority` is implemented at once (D-54).

| Interface | Used by | Operations | New `api` types |
|-----------|---------|------------|-----------------|
| `IRequestService` | UI (CU-07), C14 | `createFollowUpSeries(series)` (creates at once the requests already due, D-51), `modifySeries(seriesId, change)`, `suspendSeries(seriesId)`, `findMySeries()`, `generateDueFollowUps()` (timer, idempotent) | `NewFollowUpSeriesDto`, `FollowUpChangeDto`, `FollowUpSeriesDto`, `PlannedFollowUpDto`, `SeriesStatus` |
| `IRequestService` | UI (CU-15) | `changePriority(requestId, priority, justification)` (D-54); CU-08 uses `find(RequestFilter)` as it is (D-55) | – |
| `ISchedulingService` | UI (CU-14, CU-15) | `getDailyWorklist(date, filter)`, `reassign(appointmentId, target)` (optional professional, D-52), `getWaitingList()`, `getFreedSlotProposals()` (computed on demand, D-53) | `WorklistFilter`, `WorklistEntryDto`, `ReassignmentDto`, `WaitingRequestDto`, `FreedSlotProposalDto` |
| `IReportService` | UI (CU-03) | `getPatientHistory(filter)`, `getPatientReport(requestId)` (patient of the session, only signed versions, D-56) | `HistoryFilter`, `PatientTestDto`, `ReportAvailability`, `InvalidHistoryFilterException` |
| `IExecutionService` | C8 (CU-03) | `getPerformedOnForPatient(requestId)` (the day only, patient of the session, implemented, D-58) | – |
| `IRequestService` | C8 (CU-03) | `findMyRequestsAsPatient()` (patient of the session, whoever prescribed, implemented, D-59) | – |

### 4.5 Contracts of iteration 6 (CFG-06, #249)

Added by the iteration 6 contracts; the full contract is the Javadoc of each interface. The two new modules start as a contract and a skeleton, and the operations added to a frozen interface are default methods until their use case implements them (D-57).

| Interface | Module | Used by | Operations | New `api` types |
|-----------|--------|---------|------------|-----------------|
| `IFeedbackService` | C10 feedback | UI (CU-04) | `submitIncident(incident)`, `getMyIncidents()`, `getTestsAwaitingSurvey()`, `getMyAppointments()` (added in D-69), `submitSurvey(requestId, answers)`; patient of the session, one survey per completed test (D-64). The appointment of an incident is any appointment of the patient, in any status, checked with `ISchedulingService.findAppointmentOwnership` (D-69); implemented by CU-04-S (#282) | `NewIncidentDto`, `IncidentDto`, `IncidentStatus`, `SurveyAnswersDto`, `SurveyDto`, `InvalidFeedbackException`, `SurveyAlreadyAnsweredException` |
| `IMetricsService` | C11 metrics | UI (CU-11, CU-16, CU-22) | `physicianMetrics(period)`, `operationalReport(filter)`, `globalStatistics(period)`, `exportOperationalReport(filter, format)`, `exportGlobalStatistics(period, format)`; read-only queries, CSV export (D-63), active users from the audit (D-66). All five operations are implemented: `physicianMetrics` (#276), the two global statistics operations (#278) and the operational report with its export (#284) | `MetricsPeriod`, `OperationalReportFilter`, `PhysicianMetricsDto`, `WaitByPriorityDto`, `ResourceUseDto`, `FollowUpComplianceDto`, `OperationalReportDto`, `RoomOccupancyDto`, `GlobalStatisticsDto`, `CountByTestTypeDto`, `CountByRoleDto`, `ExportFormat`, `ExportedFile`, `InvalidMetricsFilterException` |
| `IRequestService` | C5 request | UI (CU-05) | `getFollowUpCalendar()` (active series of the patient of the session, D-65; implemented by CU-05-S, #274); the guides are `ICatalogueService.getGuides` as it is | `FollowUpCalendarEntryDto` |
| `IRequestService` | C5 request | C7 execution, C8 report, C9 image | `findOwnership(requestId)` (D-67, #271) returns the request id, patient, prescribing physician and status without an audit entry. The caller audits its access decision and calls `findById` only after authorizing access if it needs the clinical request. Image, report and execution use the lookup (#271, #273 and #272). | `RequestOwnershipDto` |
| `ISchedulingService` | C6 scheduling | C10 feedback | `findAppointmentOwnership(appointmentId)` (D-69, #282) returns the appointment id, patient and status, without the test type, room or slot and without an audit entry; the caller audits its access decision and reads the appointment only once the access is allowed (as D-67). `getPatientAppointmentsInAnyStatus(patientId)` (D-69) returns every appointment of the patient of the session, past, future and cancelled, newest first, each audited as a `READ`; the agenda `getPatientAppointments` keeps only the future appointments that are not cancelled (CU-01). Both are implemented in `SchedulingFacade`, not default methods. | `AppointmentOwnershipDto` |

The draft `export(report, format)` became two typed operations, one per report, so that each checks its own role.

## 5. Dependencies between modules

This table is the list of `<dependency>` entries between our modules in each `pom.xml` on `develop` (compile scope; every module also depends on `radio-common`, which is left out). A module depends on another one because it uses that module's interface. The rows of the planned modules (⏳) are the dependencies they are allowed to have.

| Module | Depends on | Interfaces used | On `develop` |
|--------|------------|-----------------|:---:|
| `radio-common` | – | – | ✅ |
| C1 `radio-auth` | sso-adapter, audit | `ISsoGateway`, `IAuditService` | ✅ |
| C2 `radio-configuration` | audit | `IAuditService` | ✅ |
| C3 `radio-catalogue` | audit (P-12) | `IAuditService` | ✅ |
| C4 `radio-patient` | hce-adapter, audit | `IHceGateway`, `IAuditService` | ✅ |
| C5 `radio-request` | patient, catalogue, configuration (D-41), audit | `IPatientService`, `ICatalogueService`, `IConfigurationService`, `IAuditService` | ✅ |
| C6 `radio-scheduling` | request, patient, catalogue, configuration, notification, audit (D-42) | `IRequestService`, `IPatientService`, `ICatalogueService`, `IConfigurationService`, `INotificationService`, `IAuditService` | ✅ |
| C7 `radio-execution` | scheduling (D-49), request, audit (D-48) | `ISchedulingService`, `IRequestService`, `IAuditService` | ✅ |
| C8 `radio-report` | request, execution, image, notification, audit | `IRequestService`, `IExecutionService`, `IImageService`, `INotificationService`, `IAuditService` | ✅ |
| C9 `radio-image` | pacs-adapter, request (D-48), audit | `IPacsGateway`, `IRequestService`, `IAuditService` | ✅ |
| C10 `radio-feedback` | scheduling, request, audit (D-64) | `ISchedulingService`, `IRequestService`, `IAuditService` | ✅ |
| C11 `radio-metrics` | audit (D-63) | `IAuditService`; read-only queries on the tables of the other modules (D-06) | ✅ |
| C12 `radio-notification` | configuration, catalogue, audit (D-46) | `IConfigurationService`, `ICatalogueService`, `IAuditService` | ✅ |
| C13 `radio-audit` | – | – | ✅ |
| C14 `radio-jobs` | notification, request | `INotificationService`, `IRequestService` | ✅ |
| C15 `radio-sso-adapter`, C16 `radio-hce-adapter` | – | – | ✅ |
| C17 `radio-pacs-adapter` | – | – | ✅ |
| `radio-app` | every module | – | ✅ |

The dependencies of the POMs on `develop` are exactly the ones of this table: none is missing and there is no other one (checked for #143 on 04/12/2026, with the iteration 3 PRs merged by then: #146, #147, #148, #151, #145 and #152). The only one that was not in v0.3, `radio-notification` → `radio-audit` (#146, the reads of the inbox are audited, D-10), is recorded as D-46; `radio-notification` stays at level 2. The four modules of iteration 4 declare the dependencies of their rows (#167); the two that were not in v1.0, `radio-execution` → `radio-audit` and `radio-image` → `radio-request`, are recorded as D-48. The two modules of iteration 6 declare the dependencies of their rows (#249); `radio-feedback` → `radio-request` and `radio-audit` and `radio-metrics` → `radio-audit` were not in v1.0 and are recorded as D-64 and D-63. **Checked again for the Beta baseline (#265)** on 13/12/2026 against the 19 module POMs at develop commit `bfc43aa3c29001c77cae13b396a2afca05a1fc70` (includes CU-05, CU-11 and CU-22): the table matches one to one, and `ArchitectureTest` groups the modules by package (`es.uclm.sescam.(*)`), so it already covers `radio-feedback` and `radio-metrics` with no change. The POMs and this test are unchanged at develop commit `3796f8296448f4f9157b69d33abb1d20de3d93bf`, which also includes CU-11-C and the merged execution ownership follow-up, and still unchanged at develop commit `20faeb5984136e5a60795feb3fbc4c3abfb1cf52`, which includes CU-04 (#282, #283) and CU-16 (#281, #284, #285): D-69 adds operations to existing interfaces but no dependency (`radio-feedback` → `radio-scheduling` is already D-64).

**There are no cycles.** Ordering the modules by levels shows it: each module only depends on modules of lower levels. This is also a valid build order.

| Level | Modules |
|:-----:|---------|
| – | common (shared kernel, used by every level) |
| 0 | audit, sso-adapter, hce-adapter, pacs-adapter |
| 1 | auth, catalogue, configuration, patient, metrics |
| 2 | request, notification |
| 3 | scheduling, jobs, image (it uses `IRequestService`, D-48) |
| 4 | execution, feedback |
| 5 | report |
| 6 | radio-app |

**Rules:**

- A module only uses the `api` package of another module (and `radio-common`); `ArchitectureTest` checks it and the absence of cycles on every build (D-14).
- No module depends on `radio-app`.
- The adapters do not depend on any of our modules except `radio-common`.
- External systems are reached only through their adapter (D-08). In CFG-03 the only implementations of `ISsoGateway` and `IHceGateway` are their simulators, registered in every profile; their failure modes are chosen with `radio.sso.simulator.mode` and `radio.hce.simulator.mode` (#122, #121). `radio.adapters.mode: simulator` in `application.yml` is not read by any bean yet: it is reserved for the day a real adapter exists, which will be selected with `@ConditionalOnProperty`.
- Only C5 changes the request status. C6 calls `markScheduled` and `markUnscheduled`, C7 `markPerformed`, and C8 `markReported`.
- Permissions are checked on the server with Spring Security (HU-18). This is configured in C1, and the other modules use the roles and the current user from Spring Security.
- Every access to clinical data calls `IAuditService` (CU-19-S).
- Integration failures are recorded and never block the rest of the system (integration-failure flow of CU-20, CU-21 and CU-24). For example, if the PACS is down, the physician can still write the report (HU-25).

## 6. Communication between components

| From → To | Mechanism |
|-----------|-----------|
| UI → modules | HTTP/JSON. Each module exposes its own REST api (`/api/...`). |
| Module → module | Direct Java calls through the other module's `api` interfaces (Spring dependency injection). This matches the «include» relations of the use cases. |
| Job Scheduler → modules | Periodic calls: `sendDueReminders()` and `generateDueFollowUps()`. |
| Module → database | JPA, each module with its own tables. |
| Adapters → external systems | SSO: OpenID Connect or SAML (pending decision). HCE/admission: FHIR/HL7. PACS: DICOM. Notifications: SMTP/push (stub). |

### Main flow (end to end)

1. A user logs in with the SSO: C1 → `ISsoGateway`. The role comes from the role matrix of HU-18.
2. Admissions registers a patient: C4 gets the data with `IHceGateway`. If the HCE fails, the failure is recorded and the data is entered manually.
3. A physician prescribes a test: C5 checks the patient (`IPatientService`) and the test rules (`ICatalogueService`). The request status becomes *pending appointment*.
4. Admissions books an appointment:
   - C6 only accepts a compatible slot without overlaps.
   - Then it calls `IRequestService.markScheduled`.
   - Finally it calls `INotificationService` (notification and reminder).
5. The patient confirms, cancels or asks to change the appointment (C6). A cancellation frees the slot, and the waiting list proposes the most urgent compatible request (HU-15).
6. The Job Scheduler (C14) sends the reminders that are due and generates the follow-up requests.
7. The physician records the exam execution: C7 → `IRequestService.markPerformed`.
8. The physician writes and signs the report:
   - C8 opens the images with `IImageService` (C9 → `IPacsGateway`).
   - The physician signs; the report becomes a new version that is never overwritten.
   - Then C8 calls `IRequestService.markReported` and `INotificationService` (report available).
9. The patient checks their history and the report (C8), and every access is recorded with `IAuditService`.

## 7. Component diagram

```mermaid
flowchart TB
    UI["Web UI - browser<br/>one view per role"]

    subgraph APP["radio-app - one Spring Boot application with 17 component modules"]
        subgraph BUS["Business modules"]
            AUTH["C1 radio-auth<br/>IAuthenticationService<br/>IAuthorizationService"]
            CONF["C2 radio-configuration<br/>IConfigurationService"]
            CAT["C3 radio-catalogue<br/>ICatalogueService"]
            PAT["C4 radio-patient<br/>IPatientService"]
            REQ["C5 radio-request<br/>IRequestService"]
            SCH["C6 radio-scheduling<br/>ISchedulingService"]
            EXE["C7 radio-execution<br/>IExecutionService"]
            REP["C8 radio-report<br/>IReportService"]
            IMG["C9 radio-image<br/>IImageService"]
            FBK["C10 radio-feedback<br/>IFeedbackService"]
            MET["C11 radio-metrics<br/>IMetricsService"]
        end
        subgraph CROSS["Cross-cutting modules"]
            NOT["C12 radio-notification<br/>INotificationService"]
            AUD["C13 radio-audit<br/>IAuditService"]
            JOB["C14 radio-jobs<br/>timer"]
        end
        subgraph ADP["Integration adapters - each with a simulator"]
            SSOA["C15 radio-sso-adapter<br/>ISsoGateway"]
            HCEA["C16 radio-hce-adapter<br/>IHceGateway"]
            PACSA["C17 radio-pacs-adapter<br/>IPacsGateway"]
        end
    end

    subgraph EXT["External systems"]
        DB[("Database")]
        SSO["Corporate SSO"]
        HCE["HCE / Admission"]
        PACS["RIS / PACS"]
        MAIL["Email / push service"]
    end

    UI -->|"REST HTTP/JSON - each module has its own api"| APP

    REQ -.->|IPatientService| PAT
    REQ -.->|ICatalogueService| CAT
    REQ -.->|IConfigurationService| CONF
    SCH -.->|IRequestService| REQ
    SCH -.->|IPatientService| PAT
    SCH -.->|ICatalogueService| CAT
    SCH -.->|IConfigurationService| CONF
    SCH -.->|INotificationService| NOT
    EXE -.->|ISchedulingService| SCH
    EXE -.->|IRequestService| REQ
    REP -.->|IRequestService| REQ
    REP -.->|IExecutionService| EXE
    REP -.->|IImageService| IMG
    REP -.->|INotificationService| NOT
    FBK -.->|ISchedulingService| SCH
    FBK -.->|IRequestService| REQ
    MET -.->|"read-only SQL (D-06)"| DB
    NOT -.->|IConfigurationService| CONF
    NOT -.->|ICatalogueService| CAT
    NOT -.->|IAuditService| AUD
    JOB -.->|INotificationService| NOT
    JOB -.->|IRequestService| REQ
    BUS -.->|IAuditService| AUD
    AUTH -.->|ISsoGateway| SSOA
    PAT -.->|IHceGateway| HCEA
    IMG -.->|IPacsGateway| PACSA
    IMG -.->|IRequestService| REQ

    APP -->|"JPA - each module its own tables"| DB
    SSOA -->|"OpenID Connect or SAML"| SSO
    HCEA -->|"FHIR / HL7"| HCE
    PACSA -->|DICOM| PACS
    NOT -->|"SMTP / push - stub"| MAIL
```

*Dashed arrow = Maven dependency: the module uses the interface named on the arrow. Solid arrow = communication protocol. `IAuditService` is used by C1, C2, C3, C4, C5, C6 (D-42), C7 (D-48), C8, C9, C10 (D-64), C11 (D-63) and C12 (D-46); the diagram shows it as one arrow from the business modules and one from C12. C11 reads the tables of the other modules with read-only queries (D-06, D-63), drawn as its arrow to the database; the adapters only have their simulators (D-08). Every module also uses `radio-common`, which is not drawn.*

## 8. Maven project structure

The structure matches the parent `pom.xml` (`sescam-parent`). The modules after the iteration 6 contracts, in the order of the parent POM:

```
sescam-parent (parent pom)
├── radio-common          (shared kernel)
├── radio-audit
├── radio-sso-adapter
├── radio-configuration
├── radio-catalogue
├── radio-auth
├── radio-hce-adapter     (iteration 2)
├── radio-patient
├── radio-request
├── radio-notification    (iteration 3)
├── radio-scheduling
├── radio-jobs
├── radio-pacs-adapter    (iteration 4, #167)
├── radio-image
├── radio-execution
├── radio-report
├── radio-feedback      (iteration 6, #249)
├── radio-metrics
└── radio-app             (Spring Boot application, not a component)
```

Each module has the same packages inside (D-20, P-10), `<m>` = module name without `radio-` and without hyphens (`hce-adapter` → `hceadapter`, `pacs-adapter` → `pacsadapter`), because a hyphen is not valid in a Java package:

```
es.uclm.sescam.<m>.api             interfaces I...Service / I...Gateway, DTO records, api exceptions (the only package other modules may import)
es.uclm.sescam.<m>.web             REST controllers under /api/...
es.uclm.sescam.<m>.application     implementation of the interfaces
es.uclm.sescam.<m>.domain          entities and business rules
es.uclm.sescam.<m>.infrastructure  repositories (and, in the adapters, the simulator and later the real client)
```

## 9. Coverage of the user stories and use cases

### 9.1 User stories → components

| HU | Name | Components | Block |
|----|------|------------|:-----:|
| HU-01 | Manage my appointments | C6, C12 | 2 |
| HU-02 | Notifications and reminders | C12, C14 | 2 |
| HU-03 | My test history | C8, C13 | 3 |
| HU-04 | Incidents and satisfaction surveys | C10 | 4 |
| HU-05 | Clinical guides and follow-up calendar | C3, C5 | 4 |
| HU-06 | Prescribe a diagnostic test | C5, C3, C4 | 2 |
| HU-07 | Periodic follow-up tests | C5, C14 | 3 |
| HU-08 | Request status and agendas | C5, C6 | 3 |
| HU-09 | Write, review and sign reports | C8, C12, C13 | 3 |
| HU-10 | Record exam execution and incidents | C7, C5 | 3 |
| HU-11 | Physician operational metrics | C11 | 4 |
| HU-12 | Patient demographic data | C4, C16 | 2 |
| HU-13 | Assign appointments | C6, C12 | 2 |
| HU-14 | Daily worklists | C6 | 3 |
| HU-15 | Waiting lists and priorities | C6, C5, C2 | 3 |
| HU-16 | Operational reports | C11 | 4 |
| HU-17 | System parameters | C2, C13 | 1 |
| HU-18 | Roles and permissions | C1 | 1 |
| HU-19 | Audit of access to clinical data | C13 | 1 |
| HU-20 | Corporate SSO | C1, C15 | 1 |
| HU-21 | HCE and admission integration (FHIR/HL7) | C16, C4 | 2 |
| HU-22 | Global statistics | C11 | 4 |
| HU-23 | Test type catalogue | C3 | 1 |
| HU-24 | RIS/PACS integration (DICOM) | C17, C9 | 3 |
| HU-25 | DICOM images from the report | C9, C8 | 3 |
| HU-26 | Reschedule/cancel appointments and change requests | C6, C12 | 2 |

### 9.2 Use cases → components

One use case per FR with the same number (CU-nn = FR-nn = HU-nn, D-23). The table lists the server
part `CU-nn-S` of each use case; every client part `CU-nn-C` lives in `radio-app` (D-24).

| Component | Use cases (server part) |
|-----------|-----------|
| C1 auth | CU-18, CU-20 |
| C2 configuration | CU-17 |
| C3 catalogue | CU-23, CU-05 (guides) |
| C4 patient | CU-12 |
| C5 request | CU-06, CU-07, CU-08 (status of requests), CU-15 (priority change), CU-05 (follow-up calendar) |
| C6 scheduling | CU-01, CU-13, CU-26, CU-14, CU-15, CU-08 (agenda) |
| C7 execution | CU-10 |
| C8 report | CU-09, CU-03 |
| C9 image | CU-25 |
| C10 feedback | CU-04 |
| C11 metrics | CU-11, CU-16, CU-22 |
| C12 notification | CU-02 |
| C13 audit | CU-19 |
| C14 jobs | triggers CU-02 (reminders) and CU-07 (future requests) |
| C15 sso-adapter | CU-20 (secondary actor and integration-failure flow) |
| C16 hce-adapter | CU-21 |
| C17 pacs-adapter | CU-24 |

**Result:**

- All 26 user stories and all 45 use cases are covered.
- Every component covers at least one use case, so none is unnecessary.
- The block order of the Excel works with the dependency levels of section 5:
  - block 1 only needs levels 0–1;
  - block 2 needs patient, request, scheduling, notification and jobs;
  - block 3 needs execution, report and image;
  - block 4 needs feedback and metrics.

**Note for the team:** C6 `radio-scheduling` is the biggest module (6 user stories, 11 use cases). If we want to share the work better, we could move the waiting list (HU-15) to its own module. That would make 18 modules. My proposal is to keep it in C6 for now (pending decision P-08).

## 10. Decisions and pending questions

The key decisions (D-01 to D-12) and the pending questions (P-01 to P-08) are recorded in [`DECISIONS.md`](../../DECISIONS.md). The pending questions have to be resolved at the team meeting:

- source of truth for patient data,
- SSO protocol,
- boundary between configuration and catalogue,
- database,
- UI technology,
- notification channels,
- roles,
- splitting the scheduling module.

## 11. Effort estimation

The "with AI" column uses the team's factor from the Excel (0.5), except for the meeting, which takes the same time with or without AI.

**Task 1 – initial proposal (v0.1–v0.2):** 15 h without AI, 7.5 h with AI.

**Task 2 – review and alignment with the Maven structure (this version):**

| Activity | Without AI (h) | With AI (h) |
|----------|---------------:|------------:|
| Review the draft and Pablo's feedback | 1.5 | 0.75 |
| Confirm the components and align them with the 17 Maven modules | 2.5 | 1.25 |
| Interfaces and dependencies between modules (check there are no cycles) | 2 | 1 |
| Coverage check: 26 user stories and 45 use cases | 2.5 | 1.25 |
| `DECISIONS.md` and pending questions | 1.5 | 0.75 |
| Meeting to resolve the pending questions | 1.5 | 1.5 |
| **Total** | **11.5** | **6.5** |

**Estimated saving:** 5 h.
