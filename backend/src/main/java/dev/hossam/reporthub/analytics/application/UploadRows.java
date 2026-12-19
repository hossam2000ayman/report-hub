package dev.hossam.reporthub.analytics.application;

import java.util.List;
import java.util.function.Consumer;

/**
 * Port to the stored upload rows (spec F4 D-3). Defined here, implemented by {@code ingestion}, so
 * KPIs are always computed from what was stored, by one code path, for new uploads and for F3's KPI
 * changes alike.
 */
public interface UploadRows {

    /** The active uploads of a template, one per site and month (BR-01). */
    List<UploadRef> activeUploads(long templateId);

    /**
     * Streams the rows of one upload in row order.
     *
     * @param columnKeys the template column keys wanted
     * @param row receives one value per key, as stored text ({@code null} = empty cell); the list
     *     is only valid during the call
     */
    void forEachRow(long uploadId, List<String> columnKeys, Consumer<List<String>> row);
}
