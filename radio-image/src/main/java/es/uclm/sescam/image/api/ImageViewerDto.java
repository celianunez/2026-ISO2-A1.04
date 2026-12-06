package es.uclm.sescam.image.api;

import java.util.List;
import java.util.Optional;

/**
 * Result of opening the viewer of a request (CU-25). It is also the JSON body of the REST endpoint of CU-25-S:
 * {@code { "status": "...", "viewerUrl": "...", "studies": [ ... ] }}.
 *
 * @param status    what happened
 * @param viewerUrl URL of the viewer of the newest study, to open it with one click; empty unless
 *                  {@link ViewerStatus#AVAILABLE}
 * @param studies   the studies of the request with their viewer URLs, newest first; empty unless
 *                  {@link ViewerStatus#AVAILABLE}
 */
public record ImageViewerDto(ViewerStatus status, Optional<String> viewerUrl, List<ViewerStudyDto> studies) {

    /**
     * Creates the result and makes the list of studies unmodifiable.
     *
     * @param status    what happened
     * @param viewerUrl URL of the viewer of the newest study
     * @param studies   the studies with their viewer URLs, newest first
     */
    public ImageViewerDto {
        studies = List.copyOf(studies);
    }
}
