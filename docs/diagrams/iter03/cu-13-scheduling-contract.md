# CU-13-S · Scheduling contract proposal

Iteration 2 design for the Iteration 3 contracts. Review owner: Alejandro.

## Use case

An Admissions user selects a pending diagnostic request, searches for compatible slots and reserves one. The patient is notified after the reservation commits.

## Proposed `ISchedulingService` operations

```java
List<SlotDto> findFreeSlots(String testTypeCode, LocalDate from, LocalDate to);
AppointmentDto book(long requestId, String roomCode, LocalDateTime startsAt);
```

| Type | Proposed fields |
| --- | --- |
| `SlotDto` | `String roomCode`, `LocalDateTime startsAt`, `LocalDateTime endsAt` |
| `AppointmentDto` | `long id`, `long requestId`, `SlotDto slot`, `Instant bookedAt`, `AppointmentStatus status` |

Use immutable records. Search dates are inclusive. The service returns available slots ordered by start time and room code, or an empty list when no slot fits. Reject a reversed date range or an unknown test type. The `long requestId` matches `RequestDto.id()` in `develop`. The caller supplies the room and start time for booking. The service validates the room and derives the end time from the catalogue. The calculation of booking policy boundaries for search and booking remains open for review.

## Booking rules

1. Resolve the test type from the pending request. Read the compatible room and duration through `ICatalogueService.findTestType`. Calculate the end time using that duration.
2. Take one timestamp from the injected clock per operation and derive `bookingDate` in the hospital time zone. For a slot search, this is the prospective booking date. Select the weekly schedule version with `IConfigurationService.getRoomSchedule(roomCode, bookingDate)`. Look up the candidate slot’s weekday within that version and require its entire interval to fit within the opening window. Repeat the check at booking because the applicable version or the slot’s availability can change between search and confirmation.
3. Use half-open intervals. In the same room, an occupying reservation conflicts when `existingStart < candidateEnd` and `candidateStart < existingEnd`. Back-to-back reservations are allowed.
4. Recheck overlaps inside the booking transaction with concurrency protection for the room and request. Save the appointment as `BOOKED` and coordinate the request's transition to `SCHEDULED` through the public contract of `radio-request`. The appointment and request transition should commit together.
5. Store the room, reserved interval and the timestamp used to derive `bookingDate`. Existing appointments retain their stored slot and status when the room schedule changes. Initiate the patient notification and reminder scheduling after the transaction commits.

## Schedule versioning boundary ([#95](https://github.com/celianunez/2026-ISO2-A1.04/issues/95))

| Booking date | Appointment date | Schedule used for booking |
| --- | --- | --- |
| Before `validFrom` | On or after `validFrom` | Previous version, using the appointment’s weekday |
| On or after `validFrom` | On or after the booking date | New version, using the appointment’s weekday |

A reservation made before `validFrom` keeps its stored slot and `BOOKED` status across the configuration change. The integration scenario in #95 will exercise this boundary with persisted appointments and a controlled clock.

## Review decisions

- Use `IRequestService.getPendingForScheduling()` for the Admissions queue. `RequestDto` already exposes `id`, `testTypeCode` and `patientId`. The current `RequestFilter` has no request-ID filter.
- Propose `Optional<RequestDto> findById(long requestId)` and `void markScheduled(long requestId)` for Alejandro's Iteration 3 review. These are proposed additions to `IRequestService`. The transition should require `PENDING_APPOINTMENT`, reject an already scheduled or otherwise ineligible request, and participate in the booking transaction.
- Agree on the notification and reminder operations and retry handling with the notification owner. A delivery failure after commit must preserve the reservation. The retry contract remains open.
- The architecture also lists `confirm`, `cancel`, `reschedule`, `requestChange`, `resolveChange`, `getPatientAppointments`, `getDailyWorklist`, `reassign` and `getWaitingList`. Their signatures depend on the corresponding use cases. A successful `book` returns `BOOKED`. `CONFIRMED` is a distinct state.

[Architecture proposal §4](https://github.com/celianunez/2026-ISO2-A1.04/blob/develop/docs/architecture/architecture-proposal.md) · [Current request API](https://github.com/celianunez/2026-ISO2-A1.04/blob/develop/radio-request/src/main/java/es/uclm/sescam/request/api/IRequestService.java) · [Request DTO](https://github.com/celianunez/2026-ISO2-A1.04/blob/develop/radio-request/src/main/java/es/uclm/sescam/request/api/RequestDto.java) · [Iteration 2 contracts #65](https://github.com/celianunez/2026-ISO2-A1.04/issues/65) · [Schedule versioning criterion #95](https://github.com/celianunez/2026-ISO2-A1.04/issues/95)

Use-case criteria source: `historias_de_usuario_SESCAM_v2.xlsx`, sheet `Historias`, HU-13.
