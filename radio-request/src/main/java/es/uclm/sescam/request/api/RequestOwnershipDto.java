package es.uclm.sescam.request.api;

/**
 * Who a request belongs to, for the access checks of other modules (D-67): no clinical text, so reading it is not
 * audited. The caller audits the access it then allows or denies.
 *
 * @param id          identifier of the request
 * @param patientId   health card number of the patient (D-44)
 * @param physicianId the prescribing physician, who is the assigned physician (D-47)
 * @param status      the status of the request
 */
public record RequestOwnershipDto(long id, String patientId, String physicianId, RequestStatus status) {
}
