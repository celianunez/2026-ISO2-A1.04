package es.uclm.sescam.metrics.api;

/**
 * Activity of one test type in the period (CU-22).
 *
 * @param testTypeCode   code of the test type
 * @param requests       requests prescribed
 * @param appointments   appointments booked
 * @param performedTests tests performed
 */
public record CountByTestTypeDto(String testTypeCode, long requests, long appointments, long performedTests) {
}
