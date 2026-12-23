package dev.hossam.reporthub.ingestion.domain;

import java.util.List;
import org.springframework.modulith.NamedInterface;

/** Receives a file's rows one at a time, so no reader ever holds the whole file. */
@FunctionalInterface
@NamedInterface("rows")
public interface RowSink {

    /**
     * @param rowNo the file's own row number, starting at 1 (Excel's numbering)
     * @param cells one entry per column position; {@code null} where the file has no cell
     * @return {@code false} to stop reading (e.g. too many rows)
     */
    boolean accept(int rowNo, List<RawCell> cells);

    /**
     * Called by the readers every few kilobytes of input, also while they read parts that hold no
     * rows (an xlsx's shared texts and styles), so a time budget can stop any kind of work. May
     * throw an unchecked exception, which passes through the reader unchanged.
     */
    default void checkpoint() {}
}
