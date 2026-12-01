package es.uclm.sescam.request.api;

/**
 * What a physician prescribes in CU-06. The physician is the current user: the client never sends it.
 *
 * @param patientId          identifier of an active patient (CU-12); mandatory
 * @param testTypeCode       code of a requestable test type of the catalogue (CU-23); mandatory
 * @param clinicalIndication clinical indication; mandatory
 * @param justification      justification of the test; mandatory
 * @param priority           code of a priority level configured in CU-17, for example {@code URGENT}; mandatory
 */
public record NewRequestDto(
        String patientId,
        String testTypeCode,
        String clinicalIndication,
        String justification,
        String priority) {
}
