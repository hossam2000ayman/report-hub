package dev.hossam.reporthub.ingestion.infra;

import dev.hossam.reporthub.ingestion.domain.UnreadableFileException.Reason;
import java.io.FilterInputStream;
import java.io.FilterReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;

/**
 * Hard limits both readers apply while streaming (threat model: DoS), so a small crafted file can't
 * make the server allocate or loop without bound. Every limit is far above what a valid upload
 * needs: a template has at most 50 columns, an upload at most 50,000 data rows.
 */
final class ReaderLimits {

    /** Values beyond this column can only be a mistake or an attack. */
    static final int MAX_COLUMNS = 1_024;

    /** Excel's own limit for one cell. */
    static final int MAX_CELL_CHARS = 32_767;

    /** Excel's own row limit: rows read in total, blank ones included. */
    static final int MAX_ROWS_READ = 1_048_576;

    /**
     * The longest XML tag (name plus attributes) a part may hold. SAX hands over cell text in
     * chunks, but buffers a whole tag; Excel's longest tags are a few hundred bytes.
     */
    static final int MAX_XML_TAG_BYTES = 64 * 1024;

    private ReaderLimits() {}

    /** A limit was hit; carries the reason the user is told. */
    static final class Exceeded extends IOException {
        final Reason reason;

        Exceeded(Reason reason) {
            super(reason.name(), null);
            this.reason = reason;
        }

        @Override
        public synchronized Throwable fillInStackTrace() {
            return this;
        }
    }

    /** Refuses an XML tag longer than {@link #MAX_XML_TAG_BYTES}. UTF-8 never hides {@code < >}. */
    static final class XmlTagLimit extends FilterInputStream {
        private boolean inTag;
        private int tagBytes;

        XmlTagLimit(InputStream in) {
            super(in);
        }

        @Override
        public int read() throws IOException {
            int b = super.read();
            if (b >= 0) {
                see(b);
            }
            return b;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int n = super.read(buffer, offset, length);
            for (int i = 0; i < n; i++) {
                see(buffer[offset + i]);
            }
            return n;
        }

        private void see(int b) throws Exceeded {
            if (b == '<') {
                inTag = true;
                tagBytes = 0;
            } else if (b == '>') {
                inTag = false;
            } else if (inTag && ++tagBytes > MAX_XML_TAG_BYTES) {
                throw new Exceeded(Reason.TOO_MUCH_DATA);
            }
        }
    }

    /**
     * Counts fields, field length and records of an RFC 4180 CSV as it is read, before Commons CSV
     * builds a record: a line of a million commas is refused instead of becoming a million cells.
     */
    static final class CsvLimit extends FilterReader {
        private boolean inQuotes;
        private int fieldsInRecord = 1;
        private int fieldChars;
        private int records = 1;

        CsvLimit(Reader in) {
            super(in);
        }

        @Override
        public int read() throws IOException {
            int c = super.read();
            if (c >= 0) {
                see((char) c);
            }
            return c;
        }

        @Override
        public int read(char[] buffer, int offset, int length) throws IOException {
            int n = super.read(buffer, offset, length);
            for (int i = 0; i < n; i++) {
                see(buffer[offset + i]);
            }
            return n;
        }

        private void see(char c) throws Exceeded {
            if (c == '"') {
                inQuotes = !inQuotes; // an escaped "" flips twice: no change
            } else if (!inQuotes && c == ',') {
                fieldChars = 0;
                if (++fieldsInRecord > MAX_COLUMNS) {
                    throw new Exceeded(Reason.TOO_MANY_COLUMNS);
                }
                return;
            } else if (!inQuotes && c == '\n') {
                fieldsInRecord = 1;
                fieldChars = 0;
                if (++records > MAX_ROWS_READ) {
                    throw new Exceeded(Reason.TOO_MUCH_DATA);
                }
                return;
            }
            if (++fieldChars > MAX_CELL_CHARS + 2) { // + 2: the quotes around a quoted field
                throw new Exceeded(Reason.TOO_MUCH_DATA);
            }
        }
    }
}
