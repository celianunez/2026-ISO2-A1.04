package es.uclm.sescam.image.web;

import es.uclm.sescam.common.api.ForbiddenOperationException;
import es.uclm.sescam.common.api.NotFoundException;
import es.uclm.sescam.image.api.IImageService;
import es.uclm.sescam.image.api.ImageViewerDto;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Endpoint of CU-25: the physician opens the viewer of a request from the report of CU-09. */
@RestController
@RequestMapping("/api/images")
@PreAuthorize("hasRole('PHYSICIAN')")
public class ImageController {

    private final IImageService images;

    public ImageController(IImageService images) {
        this.images = images;
    }

    /**
     * Opens the viewer. A PACS that is down or has no study is a 200 with the {@code status} of the result.
     *
     * @param requestId identifier of the request
     * @return {@code { "status", "viewerUrl", "studies" }}
     */
    @GetMapping("/viewer/{requestId}")
    public ImageViewerDto viewer(@PathVariable long requestId) {
        return images.openViewer(requestId);
    }

    @ExceptionHandler(NotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public Map<String, String> notFound(NotFoundException failure) {
        return Map.of("error", "not_found", "message", failure.getMessage());
    }

    @ExceptionHandler(ForbiddenOperationException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public Map<String, String> forbidden(ForbiddenOperationException failure) {
        return Map.of("error", "forbidden", "message", failure.getMessage());
    }
}
