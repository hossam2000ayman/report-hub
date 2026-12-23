package dev.hossam.reporthub.ingestion.domain;

import java.time.YearMonth;
import java.util.List;
import java.util.Optional;

/** Storage of uploads and their rows (V6). */
public interface UploadRepository {

    /** What is known before the rows are stored. */
    record NewUpload(
            long siteId,
            long templateId,
            YearMonth month,
            int version,
            String fileName,
            long fileSize,
            int rowCount,
            long uploadedById) {}

    Optional<Upload> findActive(long siteId, long templateId, YearMonth month);

    /** The next version number for this site, template and month (1 for the first). */
    int nextVersion(long siteId, long templateId, YearMonth month);

    void supersede(long uploadId);

    Upload insert(NewUpload upload);

    /** Stores one batch of rows (BR-02: only ever called inside the accepting transaction). */
    void insertRows(long uploadId, List<ParsedRow> rows);

    void updateRowCount(long uploadId, int rowCount);
}
