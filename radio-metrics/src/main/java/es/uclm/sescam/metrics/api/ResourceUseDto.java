package es.uclm.sescam.metrics.api;

/**
 * Use of one technical resource (CU-11): the tests performed in a room or on its equipment, by modality.
 *
 * @param roomCode       code of the room or equipment
 * @param modality       modality of the test types performed there (CU-23)
 * @param performedTests number of tests performed in the period
 */
public record ResourceUseDto(String roomCode, String modality, long performedTests) {
}
