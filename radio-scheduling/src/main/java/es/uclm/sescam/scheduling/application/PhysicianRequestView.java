package es.uclm.sescam.scheduling.application;

import es.uclm.sescam.request.api.RequestDto;
import es.uclm.sescam.scheduling.api.SlotDto;

/**
 * A request of the physician of the session with the slot of its current appointment (CU-08, D-49). Not part of the
 * {@code api}: only the REST endpoint of CU-08 returns it.
 *
 * @param request     the request, as {@code IRequestService.find} returns it
 * @param appointment room and time of the current appointment when the request is {@code SCHEDULED}; {@code null}
 *                    otherwise
 */
public record PhysicianRequestView(RequestDto request, SlotDto appointment) {
}
