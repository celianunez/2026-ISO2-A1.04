package es.uclm.sescam.request.api;

/**
 * Filters for {@link IRequestService#find(RequestFilter)} (HU-08). A {@code null} field means "no filter on that
 * field".
 *
 * @param patientId only the requests of this patient
 * @param status    only the requests in this status
 * @param priority  only the requests with this priority code
 */
public record RequestFilter(String patientId, RequestStatus status, String priority) {

    /**
     * Returns a filter that matches every request the caller may see.
     *
     * @return a filter without conditions
     */
    public static RequestFilter all() {
        return new RequestFilter(null, null, null);
    }
}
