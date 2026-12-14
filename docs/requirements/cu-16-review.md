# CU-16 – Generate operational reports

[Specification and D-35 review](https://github.com/celianunez/2026-ISO2-A1.04/issues/259) · [Client](https://github.com/celianunez/2026-ISO2-A1.04/issues/260) · [Server](https://github.com/celianunez/2026-ISO2-A1.04/issues/261) · [Iteration 6](https://github.com/celianunez/2026-ISO2-A1.04/wiki/Iteration-06)

| Field | Value |
|---|---|
| Use case | CU-16 – Generate operational reports |
| User story / FR | HU-16 / FR-16 |
| Assignment bullet | Adm·5 |
| Iteration / configuration | Iteration 6 · CFG-06 `0.7.0-beta.1` (**Beta**) |
| Server module | `radio-metrics` (David's module): engine of CU-11 (D-11) |
| Minutes / decisions | D-06, D-10, D-11, D-23, D-24, D-26, D-35, D-36, D-62, D-63 |
| Sub-issues | Client `CU-16-C`: [#260](https://github.com/celianunez/2026-ISO2-A1.04/issues/260) · Server `CU-16-S`: [#261](https://github.com/celianunez/2026-ISO2-A1.04/issues/261) |
| Owners (D-29) | Client: Celia · Server: Celia |

## Specification

[Specification reviewed by David](https://github.com/celianunez/2026-ISO2-A1.04/issues/259#issuecomment-7678557755) (D-35, D-36). Aligned with #269 and the shared engine #276.

- **Goal:** Let admissions staff generate reports on occupancy, waits and cancellations, so that they can evaluate how the service works
- **Primary actor / secondary actors:** Admissions staff / –
- **Preconditions:** The user is authenticated (CU-20) with the admissions role (CU-18). The opening hours of the rooms come from CU-17.
- **Trigger:** Admissions opens *Operational report*
- **Main flow:**
  1. Admissions chooses a period and, optionally, a test type and a priority.
  2. The server computes, with the metrics engine of CU-11: the occupancy of each room or equipment (booked time over opening time), the average waiting time and the cancellation rate.
  3. The system shows the report.
  4. Admissions exports it (CSV, as agreed in the contracts).
- **Alternative flows:**
  - A1 (step 3): no data for the filters; show the empty state and retain the configured room rows and their capacity.
- **Exceptions:**
  - E1 (step 1): invalid period, unknown test type or priority; the server rejects it (400). Report `testTypeCode` if the code is absent from the catalogue. Inactive types remain valid for historical reports. Report `priority` if the level is not configured today in Europe/Madrid, as in CU-11.
  - E2 (any step): without a session the server returns 401; a user without the admissions role receives 403.
- **Postconditions:** Nothing changes: the report is a read-only query (D-06).
- **Business rules / NFR:** Same metrics engine as CU-11 and CU-22 (D-11). The formulas (HU-16-T1) are written in the specification before coding. The export holds the same data as the screen. The access is audited (D-10).

## Indicator definitions (HU-16-T1)

- **Period.** Both dates are included in Europe/Madrid, maximum 366 days. The default end is today in Madrid and the default start is 29 days before the end. Use the half-open interval from the first midnight to the midnight after the last date. Combine optional test type and current request priority by AND.
- **Occupancy by room or equipment.** List each room with a CU-17 schedule and any additional room with a matching appointment, once each, in ascending room code order. For matching appointments starting in the period, exclude cancelled slots from booked time. A past booking without an execution (no-show) still counts. Count only the intersection of booked intervals with opening hours, counting each minute once. Outside hours contribute zero and occupancy cannot exceed 100%. Use the CU-17 timetable effective on each day. Occupancy (%) = 100 × booked minutes / open minutes. The filters restrict bookings, not capacity. Show the room code and both counts. A room with open minutes and no matching bookings shows 0%. A room with bookings but no opening hours shows zero open and booked minutes and an undefined percentage.
- **Average wait.** Follow CU-11. For each matching request whose first execution starts in the period, take elapsed seconds from prescription to actual start divided by 86,400. Average those durations once per request. No performed tests means no average.
- **Cancellation rate.** Count all matching appointments by scheduled start in the period, including cancelled ones. CU-26 reschedules move the existing appointment in place (`Appointment.moveTo`), so they add no cancellation or extra appointment. Rate (%) = 100 × cancelled / total. With no appointments the rate is undefined. Display both counts.
- **Presentation and export.** Round final averages and percentages half up to two decimals. Preserve real zeroes. Show unavailable values as a dash and leave their CSV fields blank. Show an empty state when neither appointments nor performed tests match. Export the same aggregates for the same filters and unchanged data. No individual patient data. Audit each READ separately using `metrics/operational/{from}/{to}` for consultation and `metrics/operational/export/{from}/{to}` for download.
- **Recovery.** Keep the form usable after a failed query, including the first load. Disable export until a report loads successfully and whenever the filters change.

## Client and server parts

| Part | Responsibility | Sub-issue |
|---|---|---|
| Client `CU-16-C` | Page *Operational report* for admissions: filters (period, test type, priority), occupancy by room or equipment, average wait, cancellation rate, export button, empty state and error messages. | [#260](https://github.com/celianunez/2026-ISO2-A1.04/issues/260) |
| Server `CU-16-S` | `operationalReport` and the export in `radio-metrics`, on the engine of CU-11-S (David), REST endpoints, permission check and audit. | [#261](https://github.com/celianunez/2026-ISO2-A1.04/issues/261) |

## Contracts and interfaces

- **Interfaces (`api` package):** `IMetricsService.operationalReport(OperationalReportFilter)` and `exportOperationalReport(OperationalReportFilter, ExportFormat)` ([#249](https://github.com/celianunez/2026-ISO2-A1.04/issues/249), [#269](https://github.com/celianunez/2026-ISO2-A1.04/issues/269)). The shared engine ([#276](https://github.com/celianunez/2026-ISO2-A1.04/issues/276)) uses read-only SQL and `IAuditService` (D-63).
- **Input / output:** `MetricsPeriod(from, to)` plus optional `testTypeCode` and `priority` → `OperationalReportDto` or `ExportedFile` (UTF-8 CSV with one header row).
- **Errors and exceptions:** 400 for invalid filters, 401 without a session and 403 without the Admissions role.

## CSV layout

Use the CU-22 header `Kind,Metric,Scope,Value`. Each room has three rows with its code as scope and kind `Room` (BookedMinutes, OpenMinutes, OccupancyPercentage). The four `Report` rows have empty scope (AverageWaitDays, Appointments, Cancelled, CancellationRate). All percentages are on a 0–100 scale.

## Acceptance evidence

Use an independently calculated two-room example to verify occupancy, average wait and cancellation rate. Check combined filters, empty results, undefined values, permissions and parity between screen and CSV. Record the results and links to tests in [#259](https://github.com/celianunez/2026-ISO2-A1.04/issues/259) and the [traceability matrix](https://github.com/celianunez/2026-ISO2-A1.04/wiki/Requirements-Traceability-Matrix).
