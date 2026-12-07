package es.uclm.sescam.image.api;

import java.time.LocalDate;

/**
 * A study of the request and the URL of its web viewer (A2 of CU-25: with several studies the physician chooses one).
 *
 * @param studyUid    DICOM study instance UID
 * @param modality    DICOM modality code
 * @param studyDate   date of the study
 * @param description description of the study; empty if the PACS gives none
 * @param viewerUrl   absolute {@code http(s)} URL of the web viewer for this study
 */
public record ViewerStudyDto(String studyUid, String modality, LocalDate studyDate, String description,
        String viewerUrl) {
}
