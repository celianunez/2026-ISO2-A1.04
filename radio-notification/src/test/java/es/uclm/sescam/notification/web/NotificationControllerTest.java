package es.uclm.sescam.notification.web;

import es.uclm.sescam.common.api.DomainException;
import es.uclm.sescam.common.api.ForbiddenOperationException;
import es.uclm.sescam.notification.api.INotificationService;
import es.uclm.sescam.notification.api.NotificationDto;
import es.uclm.sescam.notification.api.NotificationType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP behaviour of {@code GET /api/notifications} (test cases W1–W6 of #142): patients only, and their own inbox only.
 *
 * <p>The real advice that maps domain exceptions to HTTP lives in {@code radio-app}. This slice imports an identical
 * mapping so that the statuses the client receives can be asserted here.
 */
@WebMvcTest(NotificationController.class)
@Import({NotificationControllerTest.MethodSecurityConfig.class, NotificationControllerTest.ErrorAdvice.class})
class NotificationControllerTest {

    private static final String URL = "/api/notifications";
    private static final String P001 = "DEMO-PATIENT-001";
    private static final String P002 = "DEMO-PATIENT-002";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private INotificationService notificationService;

    @Test
    @WithMockUser(username = P001, roles = "PATIENT")
    @DisplayName("W1 · a patient gets their own inbox without a parameter")
    void aPatientGetsTheirOwnInbox() throws Exception {
        when(notificationService.getInbox(P001)).thenReturn(List.of(new NotificationDto(7,
                NotificationType.APPOINTMENT_REMINDER, "Reminder: Head CT on 05/12/2026 at 10:00, room CT-1.",
                Instant.parse("2026-12-04T09:00:00Z"))));

        mvc.perform(get(URL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(7))
                .andExpect(jsonPath("$[0].type").value("APPOINTMENT_REMINDER"))
                .andExpect(jsonPath("$[0].text").value("Reminder: Head CT on 05/12/2026 at 10:00, room CT-1."))
                .andExpect(jsonPath("$[0].createdAt").value("2026-12-04T09:00:00Z"));
    }

    @Test
    @WithMockUser(username = P001, roles = "PATIENT")
    @DisplayName("W2 · a patient can name their own identifier")
    void aPatientNamesTheirOwnIdentifier() throws Exception {
        when(notificationService.getInbox(P001)).thenReturn(List.of());

        mvc.perform(get(URL).param("patientId", P001)).andExpect(status().isOk());

        verify(notificationService).getInbox(P001);
    }

    @Test
    @WithMockUser(username = P001, roles = "PATIENT")
    @DisplayName("W3 · E2 · a patient asking for another inbox gets 403")
    void anotherPatientsInboxIsForbidden() throws Exception {
        when(notificationService.getInbox(P002))
                .thenThrow(new ForbiddenOperationException("A patient can only read their own notifications"));

        mvc.perform(get(URL).param("patientId", P002))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("forbidden"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"PHYSICIAN", "ADMISSIONS", "ADMINISTRATOR"})
    @DisplayName("W4 · E3 · a user who is not a patient gets 403")
    void aNonPatientIsForbidden(String role) throws Exception {
        mvc.perform(get(URL).with(user("u-staff-01").roles(role))).andExpect(status().isForbidden());

        verifyNoInteractions(notificationService);
    }

    @Test
    @DisplayName("W5 · an anonymous caller gets 401")
    void anAnonymousCallerIsUnauthorized() throws Exception {
        mvc.perform(get(URL)).andExpect(status().isUnauthorized());

        verifyNoInteractions(notificationService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    @WithMockUser(username = P001, roles = "PATIENT")
    @DisplayName("W6 · a blank patientId means the caller's own inbox")
    void aBlankIdentifierMeansTheOwnInbox(String blank) throws Exception {
        when(notificationService.getInbox(P001)).thenReturn(List.of());

        mvc.perform(get(URL).param("patientId", blank)).andExpect(status().isOk());

        verify(notificationService).getInbox(P001);
    }

    @TestConfiguration
    @EnableMethodSecurity
    static class MethodSecurityConfig {
    }

    /** Mirror of {@code radio-app}'s advice: only the mapping of domain errors to HTTP status. */
    @RestControllerAdvice
    static class ErrorAdvice {

        @ExceptionHandler(ForbiddenOperationException.class)
        ResponseEntity<Map<String, String>> forbidden(ForbiddenOperationException exception) {
            return body(HttpStatus.FORBIDDEN, "forbidden", exception.getMessage());
        }

        @ExceptionHandler(DomainException.class)
        ResponseEntity<Map<String, String>> badRequest(DomainException exception) {
            return body(HttpStatus.BAD_REQUEST, "bad_request", exception.getMessage());
        }

        private ResponseEntity<Map<String, String>> body(HttpStatus status, String error, String message) {
            Map<String, String> payload = new LinkedHashMap<>();
            payload.put("error", error);
            payload.put("message", message);
            return ResponseEntity.status(status).body(payload);
        }
    }
}
