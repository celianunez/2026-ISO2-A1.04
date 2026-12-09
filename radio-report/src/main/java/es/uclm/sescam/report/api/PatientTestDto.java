package es.uclm.sescam.report.api;

import java.time.LocalDate;

/**
 * A performed or reported test of the patient, as listed in their history (CU-03).
 *
 * @param requestId    identifier of the request of the test, to open its report
 * @param testTypeCode code of the test type
 * @param performedOn  day the test was performed (actual start of its execution, CU-10)
 * @param report       whether a signed report can be opened
 */
public record PatientTestDto(long requestId, String testTypeCode, LocalDate performedOn, ReportAvailability report) {
}
