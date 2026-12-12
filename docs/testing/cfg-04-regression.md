# CFG-04 regression evidence

Refs #210. Issue owner: George Hulubina. This run was prepared by Carlos with Codex assistance for independent review by David.

## Configuration and scope

- Release: `v0.5.0` / `cfg-iter04`, commit `3aa36f48fee99f70399638ca6f46b0a806c64db1`.
- Java 17, demo profile, fictitious users and isolated in-memory H2. Maven built the application from the tag.
- The HTTP checks ran against the live release, using the same login, session cookies and CSRF headers as the client. A test-only clock advanced the demo past the appointment start before recording the execution.
- `mvn -o -B verify` passed on the same tag: **709 Java tests**, including `ArchitectureTest`, with zero failures, errors or skips. The existing Mockito agent was preloaded on Windows for this local run.
- The JavaScript client suite on the same tag passed **236/236** tests.

### Local test clock

The `v0.5.0` tag does not ship a configurable clock. For this run, we built that tag and extracted the executable Spring Boot archive. We compiled a separate, test-only `RegressionClockConfiguration` Spring configuration into a temporary `fixture/` directory and appended it to the launch classpath (`BOOT-INF/classes;BOOT-INF/lib/*;fixture` on Windows). The additional bean was picked up by component scanning in the test process. It returned the current instant plus the number of seconds in a local `offset-seconds.txt` file, using Europe/Madrid as the hospital time zone.

The offset started at zero. After booking, we set it so that the application clock was a few minutes past the proposed actual end of the exam. Subsequent requests read the new offset without restarting the application. This advanced only the local test process. The production source and compiled classes from the release were used verbatim. The fixture and offset file were kept outside the release source tree and were not packaged or deployed.

## Results

| Use case | Main and alternative checks | Result |
| --- | --- | --- |
| CU-17 | Set reminder lead time and verified patient write denied | API pass |
| CU-18 | Added and removed a role and verified its next-session effect | API pass |
| CU-19 | Patient audit returned booking, signature, reads and denied access; patient denied audit API | API pass |
| CU-20 | Four roles signed in, no session 401, no-role SSO 403 | API pass |
| CU-23 | Created, listed and deactivated a fictitious test type | API pass |
| CU-06 | Prescribed a test, rejected blank justification and scoped physician list | API pass |
| CU-12 | Registered/read HCE patient; duplicate and wrong-role checks passed | API pass |
| CU-21 | HCE available and returned fictitious prefill; patient status access denied | API pass |
| CU-01 | Patient listed and confirmed own appointment, requested change; other patient denied | API pass |
| CU-02 | Booking notice visible to patient; other patient and physician could not read it | API pass |
| CU-13 | Booked a free slot, duplicate booking rejected, patient denied admissions route | API pass |
| CU-26 | Accepted a request to reschedule; repeated resolution rejected | API pass |
| CU-09 | Saved and signed exact revision, verified history and report notice; other physician denied | API pass |
| CU-10 | Rejected early entry, recorded after clock advance, added incident, verified ownership | API pass |
| CU-24 | PACS available and last check present; physician denied status page API | API pass |
| CU-25 | PACS returned 2 simulated study links; other physician denied | API pass |

## End-to-end and roles

One fictitious patient and one request went through prescription, booking, notification, rescheduling, execution, signature and discovery of two simulated PACS study links. The administrator's audit query showed the booking, signature, reads and a denied foreign-physician access. The unauthenticated, no-role and cross-role checks behaved as expected.

## Browser walkthrough

Run on the local `v0.5.0` demo with fictitious accounts and an isolated in-memory database. The test clock used Europe/Madrid and advanced past the booked slot before execution.

| Use cases | Browser evidence |
| --- | --- |
| CU-20 | Signed in as patient, physician, admissions and administrator. The no-role account was denied access. |
| CU-06 and CU-13 | Prescribed request 2 after checking rejection of a blank justification. Admissions booked appointment 2 in a free slot. |
| CU-01, CU-02 and CU-26 | The patient confirmed attendance and requested a change. Admissions rejected the request with a reason and the queue cleared. The patient saw booking, change and signed-report notices. A second patient saw no notifications. |
| CU-10 and CU-09 | Recorded execution 2 and a technical incident, saved and signed report 2, and opened its version history. A second physician could not see the first physician's reports. |
| CU-25 | From signed report 2, `View images` produced an `Open DICOM viewer` link for the simulated study, targeting a new tab. For report 1 it displayed two studies. The demo points to `pacs.example.org`, so rendering DICOM images in an external viewer was outside the available demo. |
| CU-19 | Filtered for the patient and saw booking, execution, incident, signature and image-access entries. Filtering by the second physician displayed denied image, report and execution access. |
| CU-17, CU-18, CU-23 | Saved a reminder lead-time parameter, loaded the role-management list, and opened the test-type catalogue with the active entries. |
| CU-12, CU-21 and CU-24 | Admissions opened a fictitious patient's HCE prefill before saving. The administrator's HCE and RIS/PACS status pages both showed Available. |

## Additional live CU-19 checks

Adapted the cases designed by George Hulubina in [AuditControllerTest](https://github.com/celianunez/2026-ISO2-A1.04/blob/f5b937e81cbc2f8ccf0a590ff11890a58a1b3681/radio-audit/src/test/java/es/uclm/sescam/audit/web/AuditControllerTest.java) to the released application. All five groups passed.

- Administrator results respected the user, date interval and patient resource filters.
- Consulting the audit log recorded a `READ` entry for `audit/log`.
- An invalid date returned 400.
- An anonymous call returned 401, and patient, physician and admissions calls returned 403.
- POST, PUT, PATCH and DELETE returned 405 for an authenticated administrator.

No application defect was confirmed by these checks. The browser evidence complements the full live API matrix above. Review #210 against its checklist before closing it.

## Browser follow-up — 10 December 2026

The 16 live API flows and the five groups of CU-19 checks above passed again on `v0.5.0` (`3aa36f4`). The browser used the same isolated demo and the local test clock documented above.

| Role and page | Action and result |
| --- | --- |
| Administrator · Roles and permissions (CU-18) | Assigned Admissions to a fictitious physician, then removed it. The button for the role appeared after assignment and disappeared after removal. The page reported that the change takes effect in the next session. |
| Administrator · Catalogue (CU-23) | Created the fictitious `REGRESSION-UI` test type and deactivated it. The card appeared after creation and disappeared from the active list after deactivation. |
| Administrator · HCE and RIS/PACS status (CU-21/CU-24) | Refreshed both status pages. They reported Available, and the RIS/PACS page displayed its last check. |
| Admissions · Patient management (CU-12/CU-21) | Looked up the second demo patient in HCE, verified the prefill and registered the patient from the form. |
| Patient · Patient management (CU-12, role exception) | Copied the Patients page URL from the Admissions menu. After signing in as the demo patient, opened that URL directly. The page showed “You are not allowed to do this.” and displayed no search or registration controls. |
| Physician · Report viewer (CU-25, no images) | Selected the physician’s performed request 3, for which the PACS simulator has no studies, and clicked View images. The page displayed “No images are available for this request.” and exposed no viewer link. The physician could still enter findings and save a draft. |
| Patient · Direct page access (CU-13 and administrator pages) | Opening Assign appointments or any of the six administrator pages displayed a permission error. |
| Other physician · Record execution (CU-10) | Looking up the first physician's execution displayed an ownership denial. The page stayed usable. |
| Administrator · Audit log (CU-19) | Filtered by the second physician, a date interval and patient resource. The matching failed access entries were shown, including the denied execution read. Patient, physician and admissions sessions were also refused access to the page. |

The filter and non-administrator scenarios are browser adaptations of George Hulubina's `administratorFiltersByUserDatesAndResource` and `nonAdministratorIsForbidden` cases linked in the previous section. The CU-12 browser check also applies George's wrong-role refusal scenario to the Patients page. No application defect was confirmed in this follow-up.
