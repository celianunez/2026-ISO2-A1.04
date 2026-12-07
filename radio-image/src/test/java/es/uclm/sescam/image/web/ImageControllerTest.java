package es.uclm.sescam.image.web;

import es.uclm.sescam.common.api.ForbiddenOperationException;
import es.uclm.sescam.common.api.NotFoundException;
import es.uclm.sescam.image.api.IImageService;
import es.uclm.sescam.image.api.ImageViewerDto;
import es.uclm.sescam.image.api.ViewerStatus;
import es.uclm.sescam.image.api.ViewerStudyDto;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** CU-25-S through {@code GET /api/images/viewer/{requestId}}: the JSON of the client of CU-09 and the HTTP errors. */
@WebMvcTest(ImageController.class)
@AutoConfigureMockMvc(addFilters = true)
@Import(ImageControllerTest.Security.class)
class ImageControllerTest {

    private static final String URL = "/api/images/viewer/42";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private IImageService images;

    @Test
    void aPhysicianGetsTheStatusTheViewerUrlAndTheStudies() throws Exception {
        ViewerStudyDto study = new ViewerStudyDto("1.2.3.1", "CR", LocalDate.of(2026, 12, 5), "Chest X-ray",
                "https://viewer.example/study/1.2.3.1");
        when(images.openViewer(42L)).thenReturn(new ImageViewerDto(ViewerStatus.AVAILABLE,
                Optional.of(study.viewerUrl()), List.of(study)));

        mockMvc.perform(get(URL).with(user("physician01").roles("PHYSICIAN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AVAILABLE"))
                .andExpect(jsonPath("$.viewerUrl").value("https://viewer.example/study/1.2.3.1"))
                .andExpect(jsonPath("$.studies[0].studyUid").value("1.2.3.1"))
                .andExpect(jsonPath("$.studies[0].studyDate").value("2026-12-05"));
    }

    @Test
    void aPacsThatIsDownIsA200WithTheStatus() throws Exception {
        when(images.openViewer(42L)).thenReturn(new ImageViewerDto(ViewerStatus.PACS_UNAVAILABLE, Optional.empty(),
                List.of()));

        mockMvc.perform(get(URL).with(user("physician01").roles("PHYSICIAN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PACS_UNAVAILABLE"))
                .andExpect(jsonPath("$.studies").isEmpty());
    }

    @Test
    void anUnknownRequestIs404() throws Exception {
        when(images.openViewer(42L)).thenThrow(new NotFoundException("No request with id 42"));

        mockMvc.perform(get(URL).with(user("physician01").roles("PHYSICIAN")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("not_found"));
    }

    @Test
    void theRequestOfAnotherPhysicianIs403() throws Exception {
        when(images.openViewer(42L)).thenThrow(new ForbiddenOperationException("Only the assigned physician"));

        mockMvc.perform(get(URL).with(user("physician02").roles("PHYSICIAN")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("forbidden"));
    }

    @ParameterizedTest(name = "9 role {0} is 403")
    @ValueSource(strings = {"PATIENT", "ADMISSIONS", "ADMINISTRATOR"})
    void otherRolesAreForbidden(String role) throws Exception {
        mockMvc.perform(get(URL).with(user("someone").roles(role))).andExpect(status().isForbidden());
        verifyNoInteractions(images);
    }

    @Test
    void withoutASessionIs401() throws Exception {
        mockMvc.perform(get(URL)).andExpect(status().isUnauthorized());
        verifyNoInteractions(images);
    }

    @Configuration
    @EnableMethodSecurity
    static class Security {
        @Bean
        ImageController controller(IImageService images) {
            return new ImageController(images);
        }
    }
}
