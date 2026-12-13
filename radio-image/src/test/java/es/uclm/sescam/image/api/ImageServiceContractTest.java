package es.uclm.sescam.image.api;

import es.uclm.sescam.audit.api.AuditResult;
import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.common.api.ForbiddenOperationException;
import es.uclm.sescam.common.api.NotFoundException;
import es.uclm.sescam.pacsadapter.api.IPacsGateway;
import es.uclm.sescam.pacsadapter.api.PacsStudyDto;
import es.uclm.sescam.pacsadapter.api.PacsUnavailableException;
import es.uclm.sescam.request.api.IRequestService;
import es.uclm.sescam.request.api.RequestOwnershipDto;
import es.uclm.sescam.request.api.RequestStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Contract test of {@link IImageService} (CU-25, O12 of the CFG-04 gate, #213): every result and exception that the
 * Javadoc of {@code openViewer} promises.
 *
 * <p>The test sees the implementation only through {@code IImageService}: Spring finds it by scanning the
 * {@code application} package, so this class imports nothing from {@code application}, {@code domain} or
 * {@code infrastructure}. The modules it depends on are replaced by their {@code api} interfaces.
 */
@SpringJUnitConfig(ImageServiceContractTest.Wiring.class)
class ImageServiceContractTest {

    private static final long REQUEST = 42L;
    private static final String PHYSICIAN = "physician01";
    private static final String OTHER_PHYSICIAN = "physician02";
    private static final PacsStudyDto NEWER = new PacsStudyDto("1.2.3.2", "CR", LocalDate.of(2026, 12, 2), "Thorax");
    private static final PacsStudyDto OLDER = new PacsStudyDto("1.2.3.1", "CR", LocalDate.of(2026, 12, 1), null);

    @Autowired
    private IImageService images;

    @MockitoBean
    private IRequestService requests;

    @MockitoBean
    private IPacsGateway pacs;

    @MockitoBean
    private IAuditService audit;

    @AfterEach
    void clearSession() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("AVAILABLE: the studies newest first with their viewer URLs, the first one opened, the access audited")
    void availableWithTheStudiesAndTheirViewerUrls() {
        givenRequest(RequestStatus.PERFORMED, PHYSICIAN);
        when(pacs.findStudies(REQUEST)).thenReturn(List.of(NEWER, OLDER));
        when(pacs.getViewerUrl(NEWER.studyUid())).thenReturn(Optional.of("https://pacs.test/viewer/1.2.3.2"));
        when(pacs.getViewerUrl(OLDER.studyUid())).thenReturn(Optional.of("https://pacs.test/viewer/1.2.3.1"));
        signIn(PHYSICIAN, "PHYSICIAN");

        ImageViewerDto viewer = images.openViewer(REQUEST);

        assertThat(viewer.status()).isEqualTo(ViewerStatus.AVAILABLE);
        assertThat(viewer.viewerUrl()).contains("https://pacs.test/viewer/1.2.3.2");
        assertThat(viewer.studies()).extracting(ViewerStudyDto::studyUid, ViewerStudyDto::viewerUrl).containsExactly(
                tuple("1.2.3.2", "https://pacs.test/viewer/1.2.3.2"),
                tuple("1.2.3.1", "https://pacs.test/viewer/1.2.3.1"));
        verify(audit).record(any(), eq("READ"), anyString());
    }

    @Test
    @DisplayName("NO_IMAGES: the request is performed but the PACS has no study yet")
    void noImagesWhenThePacsHasNoStudy() {
        givenRequest(RequestStatus.REPORTED, PHYSICIAN);
        when(pacs.findStudies(REQUEST)).thenReturn(List.of());
        signIn(PHYSICIAN, "PHYSICIAN");

        assertNoViewer(images.openViewer(REQUEST), ViewerStatus.NO_IMAGES);
    }

    @Test
    @DisplayName("NO_IMAGES: the test has not been performed yet, so the PACS is not asked")
    void noImagesBeforeTheTestIsPerformed() {
        givenRequest(RequestStatus.SCHEDULED, PHYSICIAN);
        signIn(PHYSICIAN, "PHYSICIAN");

        assertNoViewer(images.openViewer(REQUEST), ViewerStatus.NO_IMAGES);
        verifyNoInteractions(pacs);
    }

    @Test
    @DisplayName("PACS_UNAVAILABLE: a PACS that cannot be reached is a result, never an exception to the UI")
    void pacsUnavailableIsAResult() {
        givenRequest(RequestStatus.PERFORMED, PHYSICIAN);
        when(pacs.findStudies(anyLong())).thenThrow(new PacsUnavailableException("PACS down"));
        signIn(PHYSICIAN, "PHYSICIAN");

        assertNoViewer(images.openViewer(REQUEST), ViewerStatus.PACS_UNAVAILABLE);
    }

    @Test
    @DisplayName("403: another physician cannot open the images (D-47) and the denied access is audited")
    void anotherPhysicianIsForbiddenAndAudited() {
        givenRequest(RequestStatus.PERFORMED, PHYSICIAN);
        signIn(OTHER_PHYSICIAN, "PHYSICIAN");

        assertThatThrownBy(() -> images.openViewer(REQUEST)).isInstanceOf(ForbiddenOperationException.class);
        verify(audit).record(any(), eq("READ"), anyString(), eq(AuditResult.FAILURE));
        verify(requests, never()).findById(anyLong());   // D-67: the denied access leaves no successful READ.
        verifyNoInteractions(pacs);
    }

    @Test
    @DisplayName("404: no request has that id")
    void anUnknownRequestIsNotFound() {
        when(requests.findOwnership(REQUEST)).thenReturn(Optional.empty());
        signIn(PHYSICIAN, "PHYSICIAN");

        assertThatThrownBy(() -> images.openViewer(REQUEST)).isInstanceOf(NotFoundException.class);
        verifyNoInteractions(pacs);
    }

    @ParameterizedTest(name = "a user with role {0} is refused before anything is read")
    @ValueSource(strings = {"PATIENT", "ADMISSIONS", "ADMINISTRATOR"})
    void onlyPhysicians(String role) {
        signIn(PHYSICIAN, role);

        assertThatThrownBy(() -> images.openViewer(REQUEST)).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(requests, pacs, audit);
    }

    private void givenRequest(RequestStatus status, String physicianId) {
        when(requests.findOwnership(REQUEST)).thenReturn(Optional.of(new RequestOwnershipDto(REQUEST,
                "DEMO-PATIENT-001", physicianId, status)));
    }

    private static void assertNoViewer(ImageViewerDto viewer, ViewerStatus status) {
        assertThat(viewer.status()).isEqualTo(status);
        assertThat(viewer.viewerUrl()).isEmpty();
        assertThat(viewer.studies()).isEmpty();
    }

    private static void signIn(String user, String role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user, "",
                AuthorityUtils.createAuthorityList("ROLE_" + role)));
    }

    /** Finds the implementation by its package, without naming its class, and turns on {@code @PreAuthorize}. */
    @Configuration(proxyBeanMethods = false)
    @EnableMethodSecurity
    @ComponentScan("es.uclm.sescam.image.application")
    static class Wiring {
    }
}
