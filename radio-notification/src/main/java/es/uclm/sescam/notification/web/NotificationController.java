package es.uclm.sescam.notification.web;

import es.uclm.sescam.common.api.CurrentUser;
import es.uclm.sescam.notification.api.INotificationService;
import es.uclm.sescam.notification.api.NotificationDto;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * REST access to the inbox of the patient (CU-02, step 4).
 *
 * <p>Only patients reach it ({@code @PreAuthorize}, E3, D-09). {@code patientId} is optional: without it the caller
 * gets their own inbox. A patient asking for another inbox is denied by {@link INotificationService#getInbox}, which
 * repeats the check on the server (E2) and audits every read (D-10).
 */
@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final INotificationService notificationService;

    /**
     * Creates the controller.
     *
     * @param notificationService the notification service
     */
    public NotificationController(INotificationService notificationService) {
        this.notificationService = notificationService;
    }

    /**
     * Returns the inbox of a patient, newest first.
     *
     * @param patientId identifier of the patient; the caller if omitted
     * @return the messages of the patient; empty if there are none
     */
    @GetMapping
    @PreAuthorize("hasRole('PATIENT')")
    public List<NotificationDto> inbox(@RequestParam(required = false) String patientId) {
        String id = patientId == null || patientId.isBlank() ? CurrentUser.requireUserId() : patientId;
        return notificationService.getInbox(id);
    }
}
