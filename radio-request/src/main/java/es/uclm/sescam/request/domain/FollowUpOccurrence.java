package es.uclm.sescam.request.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.LocalDate;

/**
 * A date of a follow-up series whose request has been created (CU-07). The database allows one per position of the
 * series, so a date never gets two requests, whatever the number of runs of the timer (D-51). Never updated.
 */
@Entity
@Table(name = "follow_up_occurrences", uniqueConstraints = @UniqueConstraint(name = "uk_follow_up_occurrence",
        columnNames = {"seriesId", "series_position"}))
public class FollowUpOccurrence {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false)
    private long seriesId;

    @Column(name = "series_position", nullable = false, updatable = false)
    private int index;

    @Column(name = "planned_date", nullable = false, updatable = false)
    private LocalDate date;

    @Column(nullable = false, updatable = false)
    private long requestId;

    protected FollowUpOccurrence() {
    }

    public FollowUpOccurrence(long seriesId, int index, LocalDate date, long requestId) {
        this.seriesId = seriesId;
        this.index = index;
        this.date = date;
        this.requestId = requestId;
    }

    public long getSeriesId() {
        return seriesId;
    }

    public int getIndex() {
        return index;
    }

    public LocalDate getDate() {
        return date;
    }

    public long getRequestId() {
        return requestId;
    }
}
