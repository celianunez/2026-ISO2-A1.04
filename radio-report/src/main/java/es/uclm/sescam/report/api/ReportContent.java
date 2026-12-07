package es.uclm.sescam.report.api;

/**
 * What the physician writes in a report (CU-09). Either part may be empty in a draft; a signed version needs at least
 * one of them.
 *
 * @param findings   findings of the test
 * @param conclusion diagnostic conclusion
 */
public record ReportContent(String findings, String conclusion) {
}
