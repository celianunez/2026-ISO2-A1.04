package es.uclm.sescam.image.application;

import es.uclm.sescam.audit.api.AuditResult;
import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.common.api.ForbiddenOperationException;
import es.uclm.sescam.common.api.NotFoundException;
import es.uclm.sescam.common.api.Role;
import es.uclm.sescam.common.api.UserRef;
import es.uclm.sescam.image.api.ImageViewerDto;
import es.uclm.sescam.image.api.ViewerStatus;
import es.uclm.sescam.image.api.ViewerStudyDto;
import es.uclm.sescam.pacsadapter.api.IPacsGateway;
import es.uclm.sescam.pacsadapter.api.PacsStudyDto;
import es.uclm.sescam.pacsadapter.api.PacsUnavailableException;
import es.uclm.sescam.request.api.IRequestService;
import es.uclm.sescam.request.api.RequestDto;
import es.uclm.sescam.request.api.RequestStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** CU-25-S test cases 1 to 8 and 10 (#176), on the service with the request, PACS and audit modules mocked. */
class ImageServiceTest {

    private static final long REQUEST = 42L;
    private static final String PHYSICIAN = "physician01";
    private static final String RESOURCE = "patient/DEMO-PATIENT-001/request/42/images";
    private static final UserRef ACTOR = new UserRef(PHYSICIAN, PHYSICIAN, Role.PHYSICIAN);

    private final IRequestService requests = mock(IRequestService.class);
    private final IPacsGateway gateway = mock(IPacsGateway.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<IPacsGateway> pacs = mock(ObjectProvider.class);
    private final IAuditService audit = mock(IAuditService.class);
    private final ImageService images = new ImageService(requests, pacs, audit);

    @BeforeEach
    void physicianWithAPerformedRequest() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(PHYSICIAN, "",
                AuthorityUtils.createAuthorityList("ROLE_PHYSICIAN")));
        givenRequest(RequestStatus.PERFORMED, PHYSICIAN);
        when(pacs.getIfAvailable()).thenReturn(gateway);
    }

    @AfterEach
    void clearSession() {
        SecurityContextHolder.clearContext();
    }

    private void givenRequest(RequestStatus status, String physicianId) {
        when(requests.findById(REQUEST)).thenReturn(Optional.of(new RequestDto(REQUEST, "DEMO-PATIENT-001",
                "RX-THORAX", "Indication", "Justification", "URGENT", status, physicianId,
                Instant.parse("2026-12-01T09:00:00Z"))));
    }

    private static PacsStudyDto study(String uid, LocalDate date) {
        return new PacsStudyDto(uid, "CR", date, "Chest X-ray");
    }

    @Test
    @DisplayName("1 several studies: AVAILABLE, each with its viewer URL, and the one-click URL of the newest")
    void opensTheViewerWithTheStudies() {
        when(gateway.findStudies(REQUEST)).thenReturn(List.of(study("1.2.3.2", LocalDate.of(2026, 12, 6)),
                study("1.2.3.1", LocalDate.of(2026, 12, 5))));
        when(gateway.getViewerUrl("1.2.3.2")).thenReturn(Optional.of("https://viewer.example/study/1.2.3.2"));
        when(gateway.getViewerUrl("1.2.3.1")).thenReturn(Optional.of("https://viewer.example/study/1.2.3.1"));

        ImageViewerDto result = images.openViewer(REQUEST);

        assertThat(result.status()).isEqualTo(ViewerStatus.AVAILABLE);
        assertThat(result.viewerUrl()).contains("https://viewer.example/study/1.2.3.2");
        assertThat(result.studies()).extracting(ViewerStudyDto::studyUid).containsExactly("1.2.3.2", "1.2.3.1");
        assertThat(result.studies().get(1).viewerUrl()).isEqualTo("https://viewer.example/study/1.2.3.1");
    }

    @Test
    @DisplayName("2 no study in the PACS: NO_IMAGES")
    void saysThereAreNoImages() {
        when(gateway.findStudies(REQUEST)).thenReturn(List.of());

        ImageViewerDto result = images.openViewer(REQUEST);

        assertThat(result.status()).isEqualTo(ViewerStatus.NO_IMAGES);
        assertThat(result.viewerUrl()).isEmpty();
        assertThat(result.studies()).isEmpty();
    }

    @Test
    @DisplayName("3 the PACS is down: PACS_UNAVAILABLE, not an exception")
    void turnsAnUnavailablePacsIntoAResult() {
        when(gateway.findStudies(REQUEST)).thenThrow(new PacsUnavailableException("The PACS did not answer in time"));

        assertThat(images.openViewer(REQUEST).status()).isEqualTo(ViewerStatus.PACS_UNAVAILABLE);
    }

    @Test
    @DisplayName("3b the PACS fails while giving a viewer URL: PACS_UNAVAILABLE")
    void turnsAFailureOfTheViewerUrlIntoAResult() {
        when(gateway.findStudies(REQUEST)).thenReturn(List.of(study("1.2.3.1", LocalDate.of(2026, 12, 5))));
        when(gateway.getViewerUrl("1.2.3.1")).thenThrow(new PacsUnavailableException("The PACS cannot be reached"));

        assertThat(images.openViewer(REQUEST).status()).isEqualTo(ViewerStatus.PACS_UNAVAILABLE);
    }

    @Test
    @DisplayName("4 without the PACS adapter deployed: PACS_UNAVAILABLE")
    void worksWithoutThePacsAdapter() {
        when(pacs.getIfAvailable()).thenReturn(null);

        assertThat(images.openViewer(REQUEST).status()).isEqualTo(ViewerStatus.PACS_UNAVAILABLE);
    }

    @Test
    @DisplayName("5 a study whose UID the PACS no longer knows is left out")
    void leavesOutAStudyWithoutViewerUrl() {
        when(gateway.findStudies(REQUEST)).thenReturn(List.of(study("1.2.3.9", LocalDate.of(2026, 12, 6)),
                study("1.2.3.1", LocalDate.of(2026, 12, 5))));
        when(gateway.getViewerUrl("1.2.3.9")).thenReturn(Optional.empty());
        when(gateway.getViewerUrl("1.2.3.1")).thenReturn(Optional.of("https://viewer.example/study/1.2.3.1"));

        ImageViewerDto result = images.openViewer(REQUEST);

        assertThat(result.studies()).extracting(ViewerStudyDto::studyUid).containsExactly("1.2.3.1");
        assertThat(result.viewerUrl()).contains("https://viewer.example/study/1.2.3.1");
    }

    @Test
    @DisplayName("5b only unknown UIDs: NO_IMAGES")
    void onlyUnknownStudiesMeansNoImages() {
        when(gateway.findStudies(REQUEST)).thenReturn(List.of(study("1.2.3.9", LocalDate.of(2026, 12, 6))));
        when(gateway.getViewerUrl("1.2.3.9")).thenReturn(Optional.empty());

        assertThat(images.openViewer(REQUEST).status()).isEqualTo(ViewerStatus.NO_IMAGES);
    }

    @ParameterizedTest(name = "6 a request in {0} has no images yet and the PACS is not called")
    @EnumSource(value = RequestStatus.class, names = {"PENDING_APPOINTMENT", "SCHEDULED", "CANCELLED"})
    void aRequestNotPerformedHasNoImages(RequestStatus status) {
        givenRequest(status, PHYSICIAN);

        assertThat(images.openViewer(REQUEST).status()).isEqualTo(ViewerStatus.NO_IMAGES);
        verifyNoInteractions(gateway);
    }

    @Test
    @DisplayName("6b a reported request still opens its images")
    void aReportedRequestOpensItsImages() {
        givenRequest(RequestStatus.REPORTED, PHYSICIAN);
        when(gateway.findStudies(REQUEST)).thenReturn(List.of(study("1.2.3.1", LocalDate.of(2026, 12, 5))));
        when(gateway.getViewerUrl("1.2.3.1")).thenReturn(Optional.of("https://viewer.example/study/1.2.3.1"));

        assertThat(images.openViewer(REQUEST).status()).isEqualTo(ViewerStatus.AVAILABLE);
    }

    @Test
    @DisplayName("7 a request of another physician: 403, the denied access audited, the PACS not called")
    void deniesAndAuditsTheRequestOfAnotherPhysician() {
        givenRequest(RequestStatus.PERFORMED, "physician02");

        assertThatThrownBy(() -> images.openViewer(REQUEST)).isInstanceOf(ForbiddenOperationException.class);

        verify(audit).record(ACTOR, "READ", RESOURCE, AuditResult.FAILURE);
        verify(audit, never()).record(ACTOR, "READ", RESOURCE);
        verifyNoInteractions(gateway);
    }

    @Test
    @DisplayName("8 an unknown request: 404, nothing audited")
    void anUnknownRequestIsNotFound() {
        when(requests.findById(anyLong())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> images.openViewer(7L)).isInstanceOf(NotFoundException.class);
        verify(audit, never()).record(org.mockito.ArgumentMatchers.any(), anyString(), anyString());
        verifyNoInteractions(gateway);
    }

    @ParameterizedTest(name = "10 the access is audited as a READ also when the result is {0}")
    @EnumSource(ViewerStatus.class)
    void everyAccessIsAudited(ViewerStatus outcome) {
        switch (outcome) {
            case AVAILABLE -> {
                when(gateway.findStudies(REQUEST)).thenReturn(List.of(study("1.2.3.1", LocalDate.of(2026, 12, 5))));
                when(gateway.getViewerUrl("1.2.3.1")).thenReturn(Optional.of("https://viewer.example/study/1.2.3.1"));
            }
            case NO_IMAGES -> when(gateway.findStudies(REQUEST)).thenReturn(List.of());
            case PACS_UNAVAILABLE -> when(gateway.findStudies(REQUEST)).thenThrow(new PacsUnavailableException("down"));
        }

        assertThat(images.openViewer(REQUEST).status()).isEqualTo(outcome);
        verify(audit).record(ACTOR, "READ", RESOURCE);
    }
}
