package es.uclm.sescam.metrics.api;

import java.util.OptionalDouble;

/**
 * Average waiting time of the performed requests of one priority level (CU-11): from the prescription to the
 * performance of the test.
 *
 * @param priority         code of the priority level
 * @param performedTests   number of requests of that priority performed in the period
 * @param averageWaitDays  average waiting time in days; empty when no request was performed
 */
public record WaitByPriorityDto(String priority, long performedTests, OptionalDouble averageWaitDays) {
}
