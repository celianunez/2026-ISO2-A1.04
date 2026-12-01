# CU-13-S · Scheduling contract proposal

Iteration 2 design for the Iteration 3 contracts. Review owner: Alejandro.

## Use case

An Admissions user selects a pending diagnostic request, searches for compatible slots and reserves one. The patient is notified after the reservation commits.

```java
List<SlotDto> findFreeSlots(String testTypeCode, LocalDate from, LocalDate to);
AppointmentDto book(long requestId, String roomCode, LocalDateTime startsAt);
```

| Type | Proposed fields |
| --- | --- |
| `SlotDto` | `String roomCode`, `LocalDateTime startsAt`, `LocalDateTime endsAt` |
| `AppointmentDto` | `long id`, `long requestId`, `SlotDto slot`, `Instant bookedAt`, `AppointmentStatus status` |

Use immutable records. Search dates are inclusive. The service returns available slots ordered by start time and room code, or an empty list when no slot fits. Reject a reversed date range or an unknown test type. The `long requestId` matches `RequestDto.id()` in `develop`. Confirm how the appointment policy constrains the search and booking.

## Booking rules

1. Resolve the test type from the pending request. Read the compatible room and duration through `ICatalogueService.findTestType`. Calculate the end time using that duration.
2. Select the weekly schedule version with `IConfigurationService.getRoomSchedule(roomCode, bookingDate)`, then check the opening window for the appointment's weekday. Derive the booking date from an injected clock in the configured hospital time zone. Use today's date as the prospective booking date during slot search. This proposal follows the booking-date criterion in #95.
3. Use half-open intervals. In the same room, an occupying reservation conflicts when `existingStart < candidateEnd` and `candidateStart < existingEnd`. Back-to-back reservations are allowed.
4. Recheck overlaps inside the booking transaction with concurrency protection for the room and request. Save the appointment as `BOOKED` and coordinate the request's transition to `SCHEDULED` through the public contract of `radio-request`. The appointment and request transition should commit together.
5. Store the room, reserved interval and booking timestamp. A later configuration change affects new reservations and preserves these values on existing appointments. Trigger patient notification after the transaction commits.

## Review decisions

- Use `IRequestService.getPendingForScheduling()` for the Admissions queue. `RequestDto` already exposes `id`, `testTypeCode` and `patientId`. The current `RequestFilter` has no request-ID filter.
- Propose `Optional<RequestDto> findById(long requestId)` and `void markScheduled(long requestId)` for Alejandro's Iteration 3 review. These are proposed additions to `IRequestService`. The transition should require `PENDING_APPOINTMENT`, reject an already scheduled or otherwise ineligible request, and participate in the booking transaction.
- Agree on the post-commit notification operation and retry handling with the notification owner. A delivery failure after commit must preserve the reservation. The retry contract remains open.
- The architecture also lists `confirm`, `cancel`, `reschedule`, `requestChange`, `resolveChange`, `getPatientAppointments`, `getDailyWorklist`, `reassign` and `getWaitingList`. Their signatures depend on the corresponding use cases. A successful `book` returns `BOOKED`. `CONFIRMED` is a distinct state.

[Architecture proposal §4](https://github.com/celianunez/2026-ISO2-A1.04/blob/develop/docs/architecture/architecture-proposal.md) · [Current request API](https://github.com/celianunez/2026-ISO2-A1.04/blob/develop/radio-request/src/main/java/es/uclm/sescam/request/api/IRequestService.java) · [Request DTO](https://github.com/celianunez/2026-ISO2-A1.04/blob/develop/radio-request/src/main/java/es/uclm/sescam/request/api/RequestDto.java) · [Iteration 2 contracts #65](https://github.com/celianunez/2026-ISO2-A1.04/issues/65) · [Schedule versioning criterion #95](https://github.com/celianunez/2026-ISO2-A1.04/issues/95)

Use-case criteria source: `historias_de_usuario_SESCAM_v2.xlsx`, sheet `Historias`, HU-13.
