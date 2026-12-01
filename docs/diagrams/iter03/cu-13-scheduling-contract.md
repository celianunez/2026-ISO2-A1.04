# CU-13-S · Scheduling contract proposal

Iteration 2 design for the Iteration 3 contracts. Design reviewers: Carlos, Pablo or David (D-36). Alejandro owns the contract and architecture decisions.

## Use case

An Admissions user selects a pending diagnostic request, searches for compatible slots and reserves one. The reservation, inbox message and pending reminder are saved together. The scheduled job handles delivery after commit.

## Proposed `ISchedulingService` operations

```java
List<SlotDto> findFreeSlots(String testTypeCode, LocalDate from, LocalDate to);
AppointmentDto book(long requestId, String roomCode, LocalDateTime startsAt);
```

| Type | Proposed fields |
| --- | --- |
| `SlotDto` | `String roomCode`, `LocalDateTime startsAt`, `LocalDateTime endsAt` |
| `AppointmentDto` | `long id`, `long requestId`, `String patientId`, `SlotDto slot`, `Instant bookedAt`, `AppointmentStatus status` |

Use immutable records. Search dates are inclusive. The service returns available slots ordered by start time and room code, or an empty list when no slot fits. Reject a reversed date range or an unknown test type. The `long requestId` matches `RequestDto.id()` in `develop`. Only Admissions can search or book. An authenticated caller without the Admissions role receives HTTP 403. The caller supplies the room and start time for booking. `TestTypeDto.room()` is the only compatible room, so the supplied `roomCode` is checked against it. The service derives the end time from the test duration.

## Booking rules

1. Resolve the pending request and use its `patientId` to call `IPatientService.findById(patientId)`. Reject the booking before writing anything if the patient is missing or `PatientDto.active()` is false. Use the same `patientId` when saving the appointment so notifications and CU-01 can use it without reading the request module’s tables. Read the test type through `ICatalogueService.findTestType` and calculate the end time from its duration.
2. Take one timestamp from the injected clock per operation and derive `bookingDate` in the hospital time zone. For a slot search, this is the prospective booking date. Select the weekly schedule version with `IConfigurationService.getRoomSchedule(roomCode, bookingDate)`. Look up the candidate slot’s weekday within that version and require its entire interval to fit within the opening window. Repeat the check at booking because the applicable version or the slot’s availability can change between search and confirmation.
3. Apply `IConfigurationService.getAppointmentPolicy()` to search and booking. Include only candidate starts at least `minNoticeHours` after the operation timestamp and on or before `bookingDate.plusDays(maxHorizonDays)` in the hospital time zone. The earliest start and the last day are inclusive. Search returns only slots within those bounds. Booking rereads the policy and rejects starts outside them.
4. Use half-open intervals. In the same room, an occupying reservation conflicts when `existingStart < candidateEnd` and `candidateStart < existingEnd`. Back-to-back reservations are allowed.
5. Recheck overlaps inside the booking transaction with concurrency protection for the room and request. Save the appointment as `BOOKED` and coordinate the request's transition to `SCHEDULED` through the public contract of `radio-request`. The appointment and request transition participate in the same booking transaction as the notification writes.
6. Store the room, reserved interval and the timestamp used to derive `bookingDate`. Existing appointments retain their stored slot and status when the room schedule changes. Call `notify` to persist the inbox message and `scheduleReminder` to persist the pending reminder before committing. A failure during either write rolls back the reservation and request transition. After commit, `radio-jobs` processes due reminders through `sendDueReminders()` and retries pending deliveries on its next run.

## Schedule versioning boundary ([#95](https://github.com/celianunez/2026-ISO2-A1.04/issues/95))

| Booking date | Appointment date | Schedule used for booking |
| --- | --- | --- |
| Before `validFrom` | On or after `validFrom` | Previous version, using the appointment’s weekday |
| On or after `validFrom` | On or after the booking date | New version, using the appointment’s weekday |

A reservation made before `validFrom` keeps its stored slot and `BOOKED` status across the configuration change. The integration scenario in #95 will exercise this boundary with persisted appointments and a controlled clock.

## Review decisions

- Use `IRequestService.getPendingForScheduling()` for the Admissions queue. `RequestDto` already exposes `id`, `testTypeCode` and `patientId`. The current `RequestFilter` has no request-ID filter.
- Propose `Optional<RequestDto> findById(long requestId)` and `void markScheduled(long requestId)` for Alejandro's Iteration 3 review. These are proposed additions to `IRequestService`. The transition should require `PENDING_APPOINTMENT`, reject an already scheduled or otherwise ineligible request, and participate in the booking transaction.
- Notification design proposed by David for the Iteration 3 contracts. `scheduleReminder(long appointmentId, String patientId, String testTypeCode, LocalDateTime startsAt)` takes plain values so `radio-notification` has no dependency on `radio-scheduling`. Delivery retries belong to the job and require no additional scheduling contract.
- Alejandro will confirm the booking audit design. The current module dependency list has no `radio-scheduling` → `radio-audit` dependency.
- The architecture also lists `confirm`, `cancel`, `reschedule`, `requestChange`, `resolveChange`, `getPatientAppointments`, `getDailyWorklist`, `reassign` and `getWaitingList`. Their signatures depend on the corresponding use cases. A successful `book` returns `BOOKED`. `CONFIRMED` is a distinct state.

[Architecture proposal §4](https://github.com/celianunez/2026-ISO2-A1.04/blob/develop/docs/architecture/architecture-proposal.md) · [Current request API](https://github.com/celianunez/2026-ISO2-A1.04/blob/develop/radio-request/src/main/java/es/uclm/sescam/request/api/IRequestService.java) · [Request DTO](https://github.com/celianunez/2026-ISO2-A1.04/blob/develop/radio-request/src/main/java/es/uclm/sescam/request/api/RequestDto.java) · [Iteration 2 contracts #65](https://github.com/celianunez/2026-ISO2-A1.04/issues/65) · [Schedule versioning criterion #95](https://github.com/celianunez/2026-ISO2-A1.04/issues/95)

Use-case criteria source: `historias_de_usuario_SESCAM_v2.xlsx`, sheet `Historias`, HU-13.
