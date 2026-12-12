package es.uclm.sescam.scheduling.api;

/**
 * Filters of the daily worklist (CU-14). A {@code null} or blank field means "no filter on that field".
 *
 * @param roomCode       only the appointments of this room or equipment
 * @param professionalId only the appointments assigned to this professional (D-52)
 */
public record WorklistFilter(String roomCode, String professionalId) {

    /**
     * Returns a filter that matches every appointment of the day.
     *
     * @return a filter without conditions
     */
    public static WorklistFilter all() {
        return new WorklistFilter(null, null);
    }
}
