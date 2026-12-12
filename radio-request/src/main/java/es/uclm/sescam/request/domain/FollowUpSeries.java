package es.uclm.sescam.request.domain;

import es.uclm.sescam.request.api.SeriesStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * A follow-up series of CU-07: a test ordered for a patient with a recurrence, whose requests are created on their
 * dates (D-51).
 *
 * <p>The dates are numbered from 0. Date {@code n} is {@code anchorDate + interval × (n − anchorIndex)}: at the start
 * the anchor is the first date, and a change of the recurrence (A2) moves it to the last date already generated, so
 * the dates still to come follow the new interval and the generated ones never change. The series ends after
 * {@code repetitions} dates or at the end date, whichever of the two it has, and never has more than
 * {@link #MAX_DATES} dates.
 */
@Entity
@Table(name = "follow_up_series", indexes = {
        @Index(name = "idx_follow_up_series_physician", columnList = "physicianId"),
        @Index(name = "idx_follow_up_series_status", columnList = "status")})
public class FollowUpSeries {

    /** Most dates a series may have: a weekly follow-up for a year. */
    public static final int MAX_DATES = 52;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Version
    private Long version;

    @Column(length = 192, nullable = false, updatable = false)
    private String patientId;

    @Column(length = 64, nullable = false, updatable = false)
    private String testTypeCode;

    @Column(length = DiagnosticRequest.MAX_TEXT_LENGTH, nullable = false, updatable = false)
    private String clinicalIndication;

    @Column(length = DiagnosticRequest.MAX_TEXT_LENGTH, nullable = false, updatable = false)
    private String justification;

    @Column(length = 64, nullable = false, updatable = false)
    private String priority;

    /** The interval, as an ISO-8601 period such as {@code P3M}. */
    @Column(name = "recurrence", length = 32, nullable = false)
    private String interval;

    @Column(nullable = false, updatable = false)
    private LocalDate firstDate;

    private Integer repetitions;

    private LocalDate endDate;

    @Column(nullable = false)
    private LocalDate anchorDate;

    @Column(nullable = false)
    private int anchorIndex;

    /** Number of dates whose request has been created. */
    @Column(name = "generated_count", nullable = false)
    private int generated;

    @Enumerated(EnumType.STRING)
    @Column(length = 16, nullable = false)
    private SeriesStatus status;

    @Column(length = 192, nullable = false, updatable = false)
    private String physicianId;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    protected FollowUpSeries() {
    }

    /**
     * Creates an active series with no request generated yet. The values must have been checked by the caller.
     *
     * @param patientId          health card number of the patient
     * @param testTypeCode       code of the test type, suitable for follow-up
     * @param clinicalIndication indication copied to every request
     * @param justification      justification copied to every request
     * @param priority           code of a configured priority level
     * @param interval           positive interval between two dates
     * @param firstDate          first date, today or later
     * @param repetitions        number of dates, or {@code null} if the series has an end date
     * @param endDate            last possible date, or {@code null} if the series has a number of repetitions
     * @param physicianId        the physician who orders it, owner of its requests (D-47)
     * @param createdAt          when it is ordered
     */
    public FollowUpSeries(String patientId, String testTypeCode, String clinicalIndication, String justification,
            String priority, Period interval, LocalDate firstDate, Integer repetitions, LocalDate endDate,
            String physicianId, Instant createdAt) {
        this.patientId = patientId;
        this.testTypeCode = testTypeCode;
        this.clinicalIndication = clinicalIndication;
        this.justification = justification;
        this.priority = priority;
        this.interval = interval.toString();
        this.firstDate = firstDate;
        this.repetitions = repetitions;
        this.endDate = endDate;
        this.anchorDate = firstDate;
        this.anchorIndex = 0;
        this.generated = 0;
        this.status = SeriesStatus.ACTIVE;
        this.physicianId = physicianId;
        this.createdAt = createdAt;
    }

    /**
     * The date of a position of the series.
     *
     * @param index position, from 0; not before the anchor
     * @return its date
     */
    public LocalDate dateAt(int index) {
        return anchorDate.plus(getInterval().multipliedBy(index - anchorIndex));
    }

    /**
     * Whether the recurrence gives the series a date at this position.
     *
     * @param index position, from 0
     * @return {@code true} if the position is within the repetitions or not after the end date
     */
    public boolean hasDate(int index) {
        return repetitions != null ? index < repetitions : !dateAt(index).isAfter(endDate);
    }

    /**
     * Whether the recurrence would give the series more than {@link #MAX_DATES} dates.
     *
     * @return {@code true} if it has too many dates
     */
    public boolean exceedsMaximum() {
        return hasDate(MAX_DATES);
    }

    /**
     * The next date whose request has not been created, if the series is active and has one.
     *
     * @return the next date, or empty
     */
    public Optional<LocalDate> nextDate() {
        return status == SeriesStatus.ACTIVE && hasDate(generated) ? Optional.of(dateAt(generated)) : Optional.empty();
    }

    /**
     * The dates still to come, while the series is active.
     *
     * @return the dates after the generated ones, in order; empty if the series is not active
     */
    public List<LocalDate> datesToCome() {
        List<LocalDate> dates = new ArrayList<>();
        if (status == SeriesStatus.ACTIVE) {
            for (int index = generated; hasDate(index) && index < MAX_DATES; index++) {
                dates.add(dateAt(index));
            }
        }
        return dates;
    }

    /**
     * Records that the request of the next date has been created, and finishes the series if no date is left.
     *
     * @return the position of the date that has been generated
     */
    public int recordGenerated() {
        int index = generated;
        generated++;
        if (!hasDate(generated)) {
            status = SeriesStatus.FINISHED;
        }
        return index;
    }

    /** Stops the series (A1): no further request is generated. The caller has checked it is not finished. */
    public void suspend() {
        status = SeriesStatus.SUSPENDED;
    }

    /**
     * Changes the recurrence (A2). The dates still to come are counted from the last generated date with the new
     * interval; the series is active if it has dates to come, finished otherwise. The caller has checked the values
     * and that the series is not suspended.
     *
     * @param newInterval      the new interval
     * @param newRepetitions   the new number of dates, or {@code null}
     * @param newEndDate       the new end date, or {@code null}
     * @param lastGenerated    the date of the last generated request, or {@code null} if there is none
     */
    public void changeRecurrence(Period newInterval, Integer newRepetitions, LocalDate newEndDate,
            LocalDate lastGenerated) {
        interval = newInterval.toString();
        repetitions = newRepetitions;
        endDate = newEndDate;
        if (generated > 0 && lastGenerated != null) {
            anchorDate = lastGenerated;
            anchorIndex = generated - 1;
        } else {
            anchorDate = firstDate;
            anchorIndex = 0;
        }
        status = hasDate(generated) ? SeriesStatus.ACTIVE : SeriesStatus.FINISHED;
    }

    public Long getId() {
        return id;
    }

    public String getPatientId() {
        return patientId;
    }

    public String getTestTypeCode() {
        return testTypeCode;
    }

    public String getClinicalIndication() {
        return clinicalIndication;
    }

    public String getJustification() {
        return justification;
    }

    public String getPriority() {
        return priority;
    }

    public Period getInterval() {
        return Period.parse(interval);
    }

    public LocalDate getFirstDate() {
        return firstDate;
    }

    public Optional<Integer> getRepetitions() {
        return Optional.ofNullable(repetitions);
    }

    public Optional<LocalDate> getEndDate() {
        return Optional.ofNullable(endDate);
    }

    public int getGenerated() {
        return generated;
    }

    public SeriesStatus getStatus() {
        return status;
    }

    public String getPhysicianId() {
        return physicianId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
