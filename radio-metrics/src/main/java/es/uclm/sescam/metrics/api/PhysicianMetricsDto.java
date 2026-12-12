package es.uclm.sescam.metrics.api;

import java.util.List;

/**
 * The operational metrics of the requests of one physician (CU-11).
 *
 * @param period         the period of the metrics
 * @param waitByPriority average waiting time by priority level, in the order of the configured ranks
 * @param resourceUse    tests performed by room or equipment and modality
 * @param followUps      compliance of the follow-up series of the physician
 */
public record PhysicianMetricsDto(MetricsPeriod period, List<WaitByPriorityDto> waitByPriority,
                                  List<ResourceUseDto> resourceUse, FollowUpComplianceDto followUps) {

    /** Copies the lists, so the record stays immutable. */
    public PhysicianMetricsDto {
        waitByPriority = List.copyOf(waitByPriority);
        resourceUse = List.copyOf(resourceUse);
    }
}
