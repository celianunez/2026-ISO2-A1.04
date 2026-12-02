package es.uclm.sescam.notification.api;

import java.time.Instant;

/**
 * A message of the inbox of a patient.
 *
 * @param id        identifier of the message
 * @param type      what it is about
 * @param text      text to show
 * @param createdAt when it was stored
 */
public record NotificationDto(long id, NotificationType type, String text, Instant createdAt) {
}
