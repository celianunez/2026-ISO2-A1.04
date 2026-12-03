package es.uclm.sescam.notification.infrastructure;

import es.uclm.sescam.notification.domain.DeliveryStatus;
import es.uclm.sescam.notification.domain.Notification;
import org.springframework.data.repository.Repository;

import java.util.List;

/**
 * Storage of the inbox messages. It extends the marker {@link Repository} so that it exposes only what CU-02 needs: a
 * message is never deleted.
 */
public interface NotificationRepository extends Repository<Notification, Long> {

    /**
     * Stores a new message or the changes of an existing one.
     *
     * @param notification the message to store
     * @return the stored message, with its identifier
     */
    Notification save(Notification notification);

    /**
     * Returns the inbox of a patient, newest first (ties by identifier, newest first).
     *
     * @param patientId identifier of the patient
     * @return the messages of the patient; empty if there are none
     */
    List<Notification> findByPatientIdOrderByCreatedAtDescIdDesc(String patientId);

    /**
     * Returns the messages with a given delivery state, oldest first.
     *
     * @param delivery the delivery state, usually {@link DeliveryStatus#PENDING}
     * @return the messages in that state
     */
    List<Notification> findByDeliveryOrderById(DeliveryStatus delivery);
}
