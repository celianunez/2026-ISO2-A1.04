package es.uclm.sescam.pacsadapter.api;

import java.time.LocalDate;

/**
 * A DICOM study of a request, as known by the PACS (fictitious data only, D-08).
 *
 * @param studyUid    DICOM study instance UID
 * @param modality    DICOM modality code, for example {@code CR} or {@code US}
 * @param studyDate   date of the study
 * @param description description of the study; empty if the PACS gives none
 */
public record PacsStudyDto(String studyUid, String modality, LocalDate studyDate, String description) {
}
