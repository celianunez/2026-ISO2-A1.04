package es.uclm.sescam.metrics.domain;

/**
 * A configured priority level (CU-17), read only for its order.
 *
 * @param code code of the level
 * @param rank 1 is the most urgent
 */
public record PriorityLevel(String code, int rank) {
}
