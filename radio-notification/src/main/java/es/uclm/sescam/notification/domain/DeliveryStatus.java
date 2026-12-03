package es.uclm.sescam.notification.domain;

/**
 * Whether a message of the inbox has been delivered through the channel (email stub, P-06). The message is in the inbox
 * from the start; only its delivery can be pending (E1 of CU-02).
 */
public enum DeliveryStatus {

    /** Not delivered yet: the next run of the Scheduler tries again. */
    PENDING,

    /** Delivered once; never sent again. */
    SENT
}
