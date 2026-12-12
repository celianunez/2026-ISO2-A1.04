package es.uclm.sescam.scheduling.api;

import es.uclm.sescam.request.api.RequestDto;

/**
 * A request of the waiting list (CU-15) and how long it has been waiting.
 *
 * @param request     the request, in {@code PENDING_APPOINTMENT}
 * @param waitingDays whole days since it was prescribed, in the time zone of the hospital
 */
public record WaitingRequestDto(RequestDto request, long waitingDays) {
}
