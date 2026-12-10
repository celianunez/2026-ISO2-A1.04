package es.uclm.sescam.scheduling.api;

import es.uclm.sescam.request.api.RequestDto;

/**
 * A slot freed by a cancellation (CU-01, CU-26) and the request of the waiting list proposed for it (A1 of CU-15). A
 * proposal books nothing: admissions books it with {@link ISchedulingService#book} or ignores it (D-53).
 *
 * @param slot            the freed slot, still free and in the future
 * @param testTypeCode    test type of the cancelled appointment, which the proposed request also has
 * @param proposedRequest the most prioritised waiting request compatible with the slot (priority rank, then the oldest,
 *                        then the lowest id)
 */
public record FreedSlotProposalDto(SlotDto slot, String testTypeCode, RequestDto proposedRequest) {
}
