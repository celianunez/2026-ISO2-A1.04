package es.uclm.sescam.image.api;

/**
 * Public contract of the access to the images of a test (CU-25): opens the DICOM web viewer from the report of CU-09.
 *
 * <p>Image access policy: only the assigned physician of the request, who is the physician who prescribed it (D-47).
 * Every access is audited, also a denied one (D-10). The images stay in the PACS (D-12): this module only returns the
 * URL of the web viewer, through {@code IPacsGateway} (CU-24).
 */
public interface IImageService {

    /**
     * Opens the viewer for the images of a request. A PACS that is down or has no study never becomes an exception for
     * the UI: it is a {@link ViewerStatus} of the result, so the physician can keep writing the report (HU-25).
     *
     * @param requestId identifier of the request; it must have been performed (CU-10)
     * @return {@link ViewerStatus#AVAILABLE} with the studies and their viewer URLs, {@link ViewerStatus#NO_IMAGES}
     *         if the request has no study yet, or {@link ViewerStatus#PACS_UNAVAILABLE} if the PACS cannot be reached
     * @throws es.uclm.sescam.common.api.NotFoundException if no request has that id
     * @throws es.uclm.sescam.common.api.ForbiddenOperationException if the current user is not the assigned physician
     *                                                                of the request (the denied access is audited)
     */
    ImageViewerDto openViewer(long requestId);
}
