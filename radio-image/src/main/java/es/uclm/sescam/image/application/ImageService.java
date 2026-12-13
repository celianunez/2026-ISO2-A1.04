package es.uclm.sescam.image.application;

import es.uclm.sescam.audit.api.AuditResult;
import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.common.api.CurrentUser;
import es.uclm.sescam.common.api.ForbiddenOperationException;
import es.uclm.sescam.common.api.NotFoundException;
import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.common.api.UserRef;
import es.uclm.sescam.image.api.IImageService;
import es.uclm.sescam.image.api.ImageViewerDto;
import es.uclm.sescam.image.api.ViewerStatus;
import es.uclm.sescam.image.api.ViewerStudyDto;
import es.uclm.sescam.pacsadapter.api.IPacsGateway;
import es.uclm.sescam.pacsadapter.api.PacsStudyDto;
import es.uclm.sescam.pacsadapter.api.PacsUnavailableException;
import es.uclm.sescam.request.api.IRequestService;
import es.uclm.sescam.request.api.RequestOwnershipDto;
import es.uclm.sescam.request.api.RequestStatus;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Implements CU-25-S: the image access policy (assigned physician, D-47), the audit of every access (D-10) and the
 * call to the PACS (CU-24), whose failure is a {@link ViewerStatus#PACS_UNAVAILABLE} result, never an exception.
 *
 * <p>The PACS gateway is optional: until the adapter of CU-24 is deployed (or if it is not), the viewer answers
 * {@code PACS_UNAVAILABLE} and the application still starts (HU-25: a missing PACS never blocks the report).
 */
@Service
public class ImageService implements IImageService {

    static final String READ = "READ";

    /** A study can only exist once the test has been done (CU-10). */
    private static final Set<RequestStatus> WITH_IMAGES = Set.of(RequestStatus.PERFORMED, RequestStatus.REPORTED);

    private final IRequestService requests;
    private final ObjectProvider<IPacsGateway> pacs;
    private final IAuditService audit;

    public ImageService(IRequestService requests, ObjectProvider<IPacsGateway> pacs, IAuditService audit) {
        this.requests = requests;
        this.pacs = pacs;
        this.audit = audit;
    }

    @Override
    @PreAuthorize("hasRole('PHYSICIAN')")
    public ImageViewerDto openViewer(long requestId) {
        RequestOwnershipDto request = requests.findOwnership(requestId)
                .orElseThrow(() -> new NotFoundException("No request with id " + requestId));
        String userId = CurrentUser.requireUserId();
        UserRef physician = new UserRef(userId, userId, Role.PHYSICIAN);
        String resource = resource(request);
        if (!userId.equals(request.physicianId())) {
            audit.record(physician, READ, resource, AuditResult.FAILURE);
            throw new ForbiddenOperationException("Only the assigned physician of the request can open its images");
        }
        audit.record(physician, READ, resource);
        if (!WITH_IMAGES.contains(request.status())) {
            return noImages();
        }
        IPacsGateway gateway = pacs.getIfAvailable();
        if (gateway == null) {
            return pacsUnavailable();
        }
        try {
            List<ViewerStudyDto> studies = gateway.findStudies(requestId).stream()
                    .map(study -> withViewer(gateway, study))
                    .flatMap(Optional::stream)
                    .toList();
            if (studies.isEmpty()) {
                return noImages();
            }
            return new ImageViewerDto(ViewerStatus.AVAILABLE, Optional.of(studies.get(0).viewerUrl()), studies);
        } catch (PacsUnavailableException unavailable) {
            return pacsUnavailable();
        }
    }

    /** A study whose UID the PACS no longer knows (E2 of CU-24) is left out. */
    private static Optional<ViewerStudyDto> withViewer(IPacsGateway gateway, PacsStudyDto study) {
        return gateway.getViewerUrl(study.studyUid()).map(url -> new ViewerStudyDto(study.studyUid(), study.modality(),
                study.studyDate(), study.description() == null ? "" : study.description(), url));
    }

    private static ImageViewerDto noImages() {
        return new ImageViewerDto(ViewerStatus.NO_IMAGES, Optional.empty(), List.of());
    }

    private static ImageViewerDto pacsUnavailable() {
        return new ImageViewerDto(ViewerStatus.PACS_UNAVAILABLE, Optional.empty(), List.of());
    }

    /** Under the patient, so CU-19 finds it with the patient filter (D-38), unless it does not fit. */
    private static String resource(RequestOwnershipDto request) {
        String suffix = "request/" + request.id() + "/images";
        String path = "patient/" + request.patientId() + "/" + suffix;
        return path.length() <= IAuditService.MAX_RESOURCE_LENGTH ? path : suffix;
    }
}
