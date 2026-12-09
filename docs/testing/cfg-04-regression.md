# CFG-04 regression evidence

Refs #210. Issue owner: George Hulubina. This run was prepared by Carlos with Codex assistance for independent review by David.

## Configuration and scope

- Release: `v0.5.0` / `cfg-iter04`, commit `3aa36f48fee99f70399638ca6f46b0a806c64db1`.
- Java 17, demo profile, fictitious users and isolated in-memory H2. Maven built the application from the tag.
- The HTTP checks ran against the live release, using the same login, session cookies and CSRF headers as the client. A test-only clock advanced the demo past the appointment start before recording the execution.
- `mvn -o -B verify` passed on the same tag: **709 Java tests**, including `ArchitectureTest`, with zero failures, errors or skips. The existing Mockito agent was preloaded on Windows for this local run.
- The JavaScript client suite on the same tag passed **236/236** tests.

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

## Remaining browser walkthrough

The demo started locally, but the browser connection could not be established during verification. The table records the live API result only; the interactive verification of the pages and opening the viewer from the report are pending. No defect was confirmed by the completed checks. Keep #210 open for the browser walkthrough and record any actual application defects as separate bug issues.
