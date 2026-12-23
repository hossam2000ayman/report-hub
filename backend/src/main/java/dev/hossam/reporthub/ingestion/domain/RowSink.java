package dev.hossam.reporthub.ingestion.domain;

import java.util.List;

/** Receives a file's rows one at a time, so no reader ever holds the whole file. */
@FunctionalInterface
public interface RowSink {

    /**
     * @param rowNo the file's own row number, starting at 1 (Excel's numbering)
     * @param cells one entry per column position; {@code null} where the file has no cell
     * @return {@code false} to stop reading (e.g. too many rows)
     */
    boolean accept(int rowNo, List<RawCell> cells);
}
