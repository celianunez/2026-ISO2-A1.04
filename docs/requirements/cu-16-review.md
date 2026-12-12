# CU-16 – Generate operational reports

**Draft for requirements review · Iteration 6 · CFG-06 · 0.7.0-beta.1**

| Field | Value |
|---|---|
| Traceability | Adm·5 → HU-16 / FR-16 → CU-16-C and CU-16-S |
| Primary actor | Admissions staff (ADMISSIONS) |
| Owner | Celia · 5 SP · estimates of 14 h without AI and 7 h with AI |
| Dependencies | CU-13 appointments, CU-15 priorities, CU-17 schedules and CU-19 audit |
| Architecture | C11, shared read-only metrics engine for CU-11, CU-16 and CU-22 (D-06, D-11) |
| Status | Awaiting the CU-16 issues, the iteration 6 contract (D-26) and the CU-11 engine. No implementation or review claimed. |

[HU-16](https://github.com/celianunez/2026-ISO2-A1.04/wiki/01%29-Requirements) · [Use case catalogue](https://github.com/celianunez/2026-ISO2-A1.04/wiki/02%29-Use-Cases) · [Iteration 6](https://github.com/celianunez/2026-ISO2-A1.04/wiki/Iteration-06) · [Quality plan](../plans/sqa-plan.md) · [Decisions](../../DECISIONS.md)

## Confirmed scope

Admissions evaluates service performance through occupancy by room or equipment, average waiting time and cancellation rate. HU-16 requires period, test type and priority filters and an export. The delivery plan also calls for room selection and CSV. CU-11 covers a physician's requests and CU-22 covers system-wide administrator statistics. Neither role alone grants CU-16 access.

## Proposed specification

**Preconditions.** The user has authenticated through CU-20 and has the Admissions role. The shared engine can read appointment, request and capacity data.

**Trigger.** Admissions opens *Operational reports*.

1. Admissions chooses the reporting dates and optionally narrows the report by room, test type and priority.
2. The server verifies the role and filter values, then applies the same selection to all indicators.
3. The page shows the applied filters, occupancy per room or equipment, average waiting time in days and cancellation rate. Show the underlying counts and units so the percentages can be checked.
4. Admissions can download the displayed aggregates as CSV. Export uses the filters of the last successful report. Do not mix unsaved filter edits with earlier results.

### Alternative flows

- **A1 (step 1).** Omitting an optional filter includes all permitted values for that dimension. Combine selected filters with AND.
- **A2 (step 3).** No matching appointments. Show an empty state and retain the selection. Distinguish a known zero from an undefined rate.
- **A3 (step 3).** An indicator has no denominator. Show “Not available” for that indicator and leave its CSV field empty. Other available indicators remain visible.
- **A4 (step 4).** Admissions changes filters. Mark the previous report as stale and generate a new report before exporting those filters.

### Exceptions

- **E1 (steps 1–2).** Missing dates, reversed dates or invalid filter values. Explain which field to correct. The server repeats validation.
- **E2 (steps 2 and 4).** Reject unauthenticated and forbidden requests, including direct export attempts. Return no report data (401 or 403).
- **E3 (step 3).** A query fails. Preserve the filters and offer a retry. Never present an error as zero activity.
- **E4 (step 4).** Export fails. Show an error and retain the last successful report.

**Postconditions.** Reporting changes no appointments, requests or schedules. Follow CU-19 for access auditing. The screen and CSV contain aggregates only, with no patient identifiers, free-text clinical fields or individual records.

## Indicator decisions for review

These are candidate definitions for US-16-T1. Confirm them with the shared metrics contract before coding.

| Indicator | Candidate calculation | Decision to confirm |
|---|---|---|
| Occupancy by room | 100 × minutes occupied by matching BOOKED or CONFIRMED slots within opening hours ÷ scheduled open minutes in the period. Count overlapping minutes once per room. | Confirm reserved capacity versus actual utilisation. With a priority or test filter, keep total room capacity as the denominator. Confirm how equipment maps to rooms. |
| Mean wait | Mean elapsed time from request creation to scheduled start in days for matching non-cancelled appointments. | Confirm scheduled start versus booking or execution. This differs from the current age of a pending CU-15 request. |
| Cancellation rate | 100 × CANCELLED appointments ÷ all matching appointments, including cancellations, grouped by scheduled start. | Confirm how rescheduling and replacement appointments count. A cancellation timestamp cannot be inferred from the current status. |

- Interpret inclusive dates in Europe/Madrid using the half-open interval from the first local midnight to the midnight after the last date. Convert instants consistently before calculating durations.
- Use the schedule in force on each date for capacity. Confirm whether the priority filter uses current priority or priority at booking.
- Agree the precision, CSV encoding and column names with the engine owner. Round only for display and export. A zero denominator must never yield a fabricated percentage.

## Delivery split

| Part | Responsibility | Dependency |
|---|---|---|
| CU-16-C | Filters, report view, empty and error states, CSV action and UI tests in radio-app | Approved report and export payloads |
| CU-16-S | Authorisation, validation, read-only aggregation through radio-metrics, audit and export | Alejandro's IMetricsService contract and David's CU-11 engine |

The architecture proposes /api/metrics. Routes, DTOs and method signatures remain open until D-26. Reuse the shared engine and avoid parallel calculations in JavaScript.

## Acceptance and evidence

- [ ] US-16-T1 · Confirm the three definitions, scope and units with the team.
- [ ] US-16-T2 · Verify the shared queries against an independently calculated dataset under the agreed filters.
- [ ] US-16-T3 · Implement generation and CSV export. Verify that export matches the report, including empty values, and omits identifying data.
- [ ] US-16-T4 · Record the human-designed input values and expected results, including the boundary and permission cases, before implementing the automated checks.
- [ ] Link the parent and both parts to FR-16. Record an independent specification review in the parent issue (D-35, D-36) before analysis.
