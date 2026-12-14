package es.uclm.sescam.metrics.api;

import java.util.OptionalDouble;

/**
 * Follow-up compliance (CU-11): how many planned dates of the follow-up series (CU-07) that fell in the period were
 * performed on time. What *on time* means is written in the specification of CU-11 (HU-11-T1).
 *
 * @param dueDates          planned dates of the period
 * @param performedOnTime   of them, the ones whose test was performed on time
 * @param onTimePercentage  {@code performedOnTime} over {@code dueDates}, from 0 to 100; empty when there are no due
 *                          dates
 */
public record FollowUpComplianceDto(long dueDates, long performedOnTime, OptionalDouble onTimePercentage) {
}
