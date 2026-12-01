package es.uclm.sescam.patient.api;

import java.util.List;
import java.util.Optional;

/**
 * Public contract of the patient demographic data (CU-12).
 *
 * <p>A patient is identified by their {@code identifier} (health card number), which is unique and never changes.
 * When the patient exists in HCE / admission, HCE is the source of truth for their data and the local record is the
 * copy the system works with (P-01, D-27). Deactivation is logical: the patient keeps their history but cannot
 * receive new requests or appointments.
 *
 * <p>Only admissions staff may register, update or deactivate patients (Spring Security, D-09). The reads are also
 * used by other modules under their own authorization, for example CU-06 by a physician. Every read and change of
 * patient data is audited with the current user (D-10).
 */
public interface IPatientService {

    /**
     * Looks for a patient before registering or editing them: first the local records, then HCE (CU-12 main flow).
     * HCE being unavailable is a normal outcome, not an error: admissions can go on with a manual registration (D-08).
     *
     * @param identifier patient identifier; must not be null or blank
     * @return {@code LOCAL_MATCH} with the stored patient (active or not), {@code HCE_MATCH} with the HCE data to
     *         prefill the form, {@code NOT_FOUND} if neither has the patient, or {@code HCE_UNAVAILABLE}
     */
    PatientLookupDto lookUp(String identifier);

    /**
     * Registers a new, active patient with the data confirmed by admissions.
     *
     * @param identifier patient identifier; unique
     * @param data       demographic and contact data
     * @return the registered patient
     * @throws DuplicatePatientException if a patient with that identifier already exists (active or not)
     * @throws InvalidPatientException   if a mandatory field is missing or a value is not valid
     */
    PatientDto register(String identifier, PatientDataDto data);

    /**
     * Changes the demographic and contact data of a patient. The identifier and the active flag do not change.
     *
     * @param identifier patient identifier
     * @param data       new data
     * @return the updated patient
     * @throws es.uclm.sescam.common.api.NotFoundException if no patient has that identifier
     * @throws InvalidPatientException if a mandatory field is missing or a value is not valid
     */
    PatientDto update(String identifier, PatientDataDto data);

    /**
     * Deactivates a patient (logical deactivation). Nothing changes if the patient is already inactive.
     *
     * @param identifier patient identifier
     * @throws es.uclm.sescam.common.api.NotFoundException if no patient has that identifier
     */
    void deactivate(String identifier);

    /**
     * Finds a local patient, active or not. Other modules use it to check that a patient exists and is active, for
     * example CU-06 before creating a request.
     *
     * @param identifier patient identifier
     * @return the patient, or empty if there is no local patient with that identifier
     */
    Optional<PatientDto> findById(String identifier);

    /**
     * Searches the local patients.
     *
     * @param criteria what to look for
     * @return the matching patients, ordered by name; empty if there are none
     */
    List<PatientDto> search(PatientSearchCriteria criteria);
}
