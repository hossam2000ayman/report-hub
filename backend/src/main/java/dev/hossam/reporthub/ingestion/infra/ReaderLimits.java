package dev.hossam.reporthub.ingestion.infra;

import dev.hossam.reporthub.ingestion.domain.UnreadableFileException.Reason;
import java.io.FilterReader;
import java.io.IOException;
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
     * The longest XML tag (name plus attributes, in characters) a part may hold. SAX hands over
     * cell text in chunks, but buffers a whole tag; Excel's longest tags are a few hundred bytes.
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

    /**
     * Refuses an XML tag longer than {@link #MAX_XML_TAG_BYTES} characters. It reads the very
     * characters the parser reads (both see one strictly decoded UTF-8 stream, see {@code
     * XlsxRowReader}), so the two can't disagree about where a tag ends. A {@code >} inside a
     * quoted attribute value doesn't end the tag (legal XML), so quotes are tracked. Comments and
     * CDATA count as tags: Excel writes neither, so a long one is refused too.
     */
    static final class XmlTagLimit extends FilterReader {
        private boolean inTag;
        private char quote; // 0, or the quote character an attribute value is open with
        private int tagChars;

        XmlTagLimit(Reader in) {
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
            if (!inTag) {
                if (c == '<') {
                    inTag = true;
                    quote = 0;
                    tagChars = 0;
                }
                return;
            }
            if (++tagChars > MAX_XML_TAG_BYTES) {
                throw new Exceeded(Reason.TOO_MUCH_DATA);
            }
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                }
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '>') {
                inTag = false;
            }
        }
    }

    /**
     * Counts fields, field length and records of an RFC 4180 CSV as it is read, before Commons CSV
     * builds a record: a line of a million commas is refused instead of becoming a million cells.
     * Follows Commons CSV's lexer exactly: a quote opens a quoted field only as a field's first
     * character, {@code ""} inside it is an escaped quote, and CR, LF or CRLF end a record.
     */
    static final class CsvLimit extends FilterReader {
        private enum State {
            FIELD_START,
            UNQUOTED,
            QUOTED,
            QUOTE_IN_QUOTED
        }

        private State state = State.FIELD_START;
        private boolean afterCr;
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
            boolean lfAfterCr = afterCr && c == '\n';
            afterCr = c == '\r';
            switch (state) {
                case QUOTED -> {
                    if (c == '"') {
                        state = State.QUOTE_IN_QUOTED;
                    } else {
                        countChar(); // commas and line breaks are text here
                    }
                }
                case QUOTE_IN_QUOTED -> {
                    if (c == '"') {
                        state = State.QUOTED; // "" = one quote character
                        countChar();
                    } else {
                        outside(c, lfAfterCr);
                    }
                }
                case FIELD_START -> {
                    if (c == '"') {
                        state = State.QUOTED;
                    } else {
                        outside(c, lfAfterCr);
                    }
                }
                case UNQUOTED -> outside(c, lfAfterCr);
            }
        }

        /** A character outside quotes: a delimiter, a line break, or field text. */
        private void outside(char c, boolean lfAfterCr) throws Exceeded {
            if (c == ',') {
                state = State.FIELD_START;
                fieldChars = 0;
                if (++fieldsInRecord > MAX_COLUMNS) {
                    throw new Exceeded(Reason.TOO_MANY_COLUMNS);
                }
            } else if (c == '\r' || c == '\n') {
                state = State.FIELD_START;
                fieldChars = 0;
                fieldsInRecord = 1;
                if (!lfAfterCr && ++records > MAX_ROWS_READ) {
                    throw new Exceeded(Reason.TOO_MUCH_DATA);
                }
            } else {
                state = State.UNQUOTED;
                countChar();
            }
        }

        private void countChar() throws Exceeded {
            if (++fieldChars > MAX_CELL_CHARS) {
                throw new Exceeded(Reason.TOO_MUCH_DATA);
            }
        }
    }
}
