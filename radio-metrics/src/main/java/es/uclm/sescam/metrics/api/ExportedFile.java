package es.uclm.sescam.metrics.api;

/**
 * An exported report, ready to be downloaded (CU-16, CU-22). It holds the same figures as the screen.
 *
 * @param fileName    name of the file, for example {@code operational-report-2026-12-01-2026-12-31.csv}
 * @param contentType media type of the content, for example {@code text/csv}
 * @param content     the bytes of the file
 */
public record ExportedFile(String fileName, String contentType, byte[] content) {

    /** Copies the bytes, so the record stays immutable. */
    public ExportedFile {
        content = content.clone();
    }

    /**
     * Returns a copy of the bytes of the file.
     *
     * @return the content
     */
    @Override
    public byte[] content() {
        return content.clone();
    }
}
