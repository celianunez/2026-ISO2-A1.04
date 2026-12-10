package es.uclm.sescam.request.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * One change of the priority of a request (CU-15): who changed it, from which level to which, when and why. Kept by
 * {@code radio-request} because the audit log has no room for a free-text justification (D-54). Never updated.
 */
@Entity
@Table(name = "request_priority_changes", indexes = @Index(name = "idx_priority_changes_request",
        columnList = "requestId"))
public class PriorityChange {

    /** Longest justification that is stored. */
    public static final int MAX_JUSTIFICATION_LENGTH = 1000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false)
    private long requestId;

    @Column(length = 64, nullable = false, updatable = false)
    private String previousPriority;

    @Column(length = 64, nullable = false, updatable = false)
    private String newPriority;

    @Column(length = MAX_JUSTIFICATION_LENGTH, nullable = false, updatable = false)
    private String justification;

    @Column(length = 192, nullable = false, updatable = false)
    private String changedBy;

    @Column(nullable = false, updatable = false)
    private Instant changedAt;

    protected PriorityChange() {
    }

    public PriorityChange(long requestId, String previousPriority, String newPriority, String justification,
            String changedBy, Instant changedAt) {
        this.requestId = requestId;
        this.previousPriority = previousPriority;
        this.newPriority = newPriority;
        this.justification = justification;
        this.changedBy = changedBy;
        this.changedAt = changedAt;
    }

    public long getRequestId() {
        return requestId;
    }

    public String getPreviousPriority() {
        return previousPriority;
    }

    public String getNewPriority() {
        return newPriority;
    }

    public String getJustification() {
        return justification;
    }

    public String getChangedBy() {
        return changedBy;
    }
}
