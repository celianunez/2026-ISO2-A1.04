package es.uclm.sescam.pacsadapter.api;

import java.util.List;
import java.util.Optional;

/**
 * Gateway to the RIS/PACS of the hospital (CU-24, D-08).
 *
 * <p>The real system would be reached with DICOM (query C-FIND, retrieve through a WADO-like web viewer); in this
 * project it is simulated, with the failure modes {@code up}, {@code unavailable}, {@code timeout} and {@code error}
 * of the SSO and HCE simulators. Images are never copied or stored by the system (D-12): the adapter only returns the
 * studies and the URL of the web viewer.
 *
 * <p>When the PACS cannot be reached, every operation except {@link #getStatus()} throws
 * {@link PacsUnavailableException}; the adapter keeps the failure so that the status page (CU-24) can show it, and the
 * caller (CU-25) turns it into a "PACS unavailable" result, so the rest of the system keeps working (the report of
 * CU-09 can still be written, HU-25).
 */
public interface IPacsGateway {

    /**
     * Returns the studies of a diagnostic request in the PACS (the request id is the accession number of the study).
     *
     * @param requestId identifier of the request (CU-06)
     * @return the studies, newest first, or an empty list if the request has no study in the PACS yet (A1 of CU-24)
     * @throws PacsUnavailableException if the PACS cannot be reached or does not answer in time (E1 of CU-24)
     */
    List<PacsStudyDto> findStudies(long requestId);

    /**
     * Returns the URL of the web viewer for a study. The viewer retrieves the images from the PACS; nothing is copied.
     *
     * @param studyUid DICOM study instance UID, as returned by {@link #findStudies(long)}; must not be blank
     * @return the absolute {@code http(s)} URL of the viewer, or empty if the PACS has no study with that UID (E2 of
     *         CU-24)
     * @throws PacsUnavailableException if the PACS cannot be reached or does not answer in time
     */
    Optional<String> getViewerUrl(String studyUid);

    /**
     * Returns the state of the integration, for the status page of CU-24 (administrator only). Never fails: it reports
     * the last known state and the failures kept by the adapter.
     *
     * @return the state of the connection, the time of the last check and the latest failures
     */
    PacsStatusDto getStatus();
}
