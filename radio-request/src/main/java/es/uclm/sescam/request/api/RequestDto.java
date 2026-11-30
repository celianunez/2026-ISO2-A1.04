package es.uclm.sescam.request.api;

import java.time.Instant;

/**
 * A diagnostic request, as returned by {@link IRequestService}.
 *
 * @param id                 identifier of the request, assigned by the request module
 * @param patientId          identifier of the patient
 * @param testTypeCode       code of the test type
 * @param clinicalIndication clinical indication
 * @param justification      justification of the test
 * @param priority           code of the priority level, for example {@code URGENT}
 * @param status             current status of the request
 * @param physicianId        user id of the physician who prescribed it
 * @param createdAt          when it was prescribed
 */
public record RequestDto(
        long id,
        String patientId,
        String testTypeCode,
        String clinicalIndication,
        String justification,
        String priority,
        RequestStatus status,
        String physicianId,
        Instant createdAt) {
}
