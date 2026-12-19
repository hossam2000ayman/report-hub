package dev.hossam.reporthub.ingestion.domain;

import java.util.List;

/**
 * The result of one validation pass over a file.
 *
 * @param rowCount valid non-empty data rows (meaningful only when {@link #valid()})
 * @param errors the first {@link ErrorCollector#MAX_KEPT} problems, in file order
 * @param totalErrors all problems found, kept or not (D-1)
 */
public record UploadReport(
        int rowCount, List<UploadProblem> errors, int totalErrors, boolean truncated) {

    public UploadReport {
        errors = List.copyOf(errors);
    }

    /** BR-02: the file may be stored only when nothing at all is wrong. */
    public boolean valid() {
        return totalErrors == 0;
    }
}
