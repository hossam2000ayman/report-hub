package dev.hossam.reporthub.ingestion.domain;

import java.nio.file.Path;

/**
 * Port to the file readers in {@code ingestion.infra} (streaming POI SAX and Commons CSV). The
 * application layer validates through it without knowing any file format details.
 */
public interface SpreadsheetReader {

    /**
     * Decides the format from the file's first bytes and its name (BR-02): a renamed PDF, an old
     * {@code .xls} or a password-protected workbook is refused here, before any parsing.
     */
    UploadValidator.Format detect(Path file, String fileName) throws UnreadableFileException;

    /**
     * {@link #detect} plus the preparation a format needs (an xlsx's checked copy, security review
     * H1), done once; the result is read as often as needed and closed by the caller.
     */
    Prepared prepare(Path file, String fileName) throws UnreadableFileException;

    /** A detected, checked file. */
    interface Prepared extends AutoCloseable {
        UploadValidator.Format format();

        void read(RowSink sink) throws UnreadableFileException;

        @Override
        void close();
    }

    /** Streams every row to the sink, in file order, until the end or until the sink says stop. */
    void read(Path file, UploadValidator.Format format, RowSink sink)
            throws UnreadableFileException;
}
