package es.uclm.sescam.image.application;

import es.uclm.sescam.audit.api.IAuditService;
import es.uclm.sescam.image.api.IImageService;
import es.uclm.sescam.pacsadapter.api.IPacsGateway;
import es.uclm.sescam.request.api.IRequestService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;

/** CU-25-S test case 9 on the service itself: only physicians may open the viewer, also when called from Java. */
@SpringJUnitConfig({ImageService.class, ImageServiceSecurityTest.MethodSecurity.class})
class ImageServiceSecurityTest {

    @Autowired
    private IImageService images;

    @MockitoBean
    private IRequestService requests;

    @MockitoBean
    private IPacsGateway gateway;

    @MockitoBean
    private IAuditService audit;

    @ParameterizedTest(name = "9 a user with role {0} cannot open the viewer")
    @ValueSource(strings = {"PATIENT", "ADMISSIONS", "ADMINISTRATOR"})
    void onlyPhysiciansOpenTheViewer(String role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("someone", "",
                AuthorityUtils.createAuthorityList("ROLE_" + role)));
        try {
            assertThatThrownBy(() -> images.openViewer(42L)).isInstanceOf(AccessDeniedException.class);
            verifyNoInteractions(requests, gateway, audit);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableMethodSecurity
    static class MethodSecurity {
    }
}
