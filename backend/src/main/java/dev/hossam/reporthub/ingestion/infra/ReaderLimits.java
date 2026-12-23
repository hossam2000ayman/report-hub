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

    /**
     * The XML declaration, e.g. {@code <?xml version="1.0" encoding="UTF-8" standalone="yes"?>}.
     */
    static final int MAX_XML_DECLARATION = 256;

    /** How often a single-character read calls the checkpoint. */
    static final int CHECKPOINT_CHARS = 8 * 1024;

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
     * quoted attribute value doesn't end a tag (legal XML), so quotes are tracked. Excel never
     * writes comments, CDATA, DTDs or processing instructions, and a parser buffers each of them
     * whole: any {@code <!} is refused, and {@code <?} only as the XML declaration at the very
     * start of a part, at most {@link #MAX_XML_DECLARATION} characters.
     */
    static final class XmlTagLimit extends FilterReader {
        private enum State {
            TEXT,
            OPENED, // just after '<'
            ELEMENT,
            DECLARATION
        }

        private State state = State.TEXT;
        private char quote; // 0, or the quote character a value is open with
        private boolean afterQuestionMark;
        private boolean anyTagSeen;
        private long position; // characters read so far
        private int declarationChars;
        private int tagChars;

        private final Runnable checkpoint;
        private int sinceCheckpoint;

        XmlTagLimit(Reader in, Runnable checkpoint) {
            super(in);
            this.checkpoint = checkpoint;
        }

        @Override
        public int read() throws IOException {
            if (++sinceCheckpoint >= CHECKPOINT_CHARS) {
                sinceCheckpoint = 0;
                checkpoint.run();
            }
            int c = super.read();
            if (c >= 0) {
                see((char) c);
            }
            return c;
        }

        @Override
        public int read(char[] buffer, int offset, int length) throws IOException {
            checkpoint.run(); // once per buffer (parsers read a few KB at a time)
            int n = super.read(buffer, offset, length);
            for (int i = 0; i < n; i++) {
                see(buffer[offset + i]);
            }
            return n;
        }

        private void see(char c) throws Exceeded {
            position++;
            switch (state) {
                case TEXT -> {
                    if (c == '<') {
                        state = State.OPENED;
                        quote = 0;
                        afterQuestionMark = false;
                        tagChars = 0;
                    }
                }
                case OPENED -> {
                    count(MAX_XML_TAG_BYTES, Reason.TOO_MUCH_DATA);
                    boolean first = !anyTagSeen;
                    anyTagSeen = true;
                    if (c == '!') {
                        throw new Exceeded(Reason.DAMAGED); // comment, CDATA or DTD: not from Excel
                    } else if (c == '?') {
                        if (!first || position != 2) {
                            throw new Exceeded(Reason.DAMAGED); // only the XML declaration, first
                        }
                        state = State.DECLARATION;
                        declarationChars = 0;
                    } else {
                        state = State.ELEMENT;
                        quoted(c);
                    }
                }
                case ELEMENT -> {
                    count(MAX_XML_TAG_BYTES, Reason.TOO_MUCH_DATA);
                    quoted(c);
                }
                case DECLARATION -> {
                    count(MAX_XML_DECLARATION, Reason.DAMAGED);
                    declaration(c);
                }
            }
        }

        private void count(int max, Reason reason) throws Exceeded {
            if (++tagChars > max) {
                throw new Exceeded(reason);
            }
        }

        /**
         * {@code <?xml version="1.0" encoding="UTF-8" standalone="yes"?>} and nothing else: the
         * target must be {@code xml}, only the characters such a declaration uses are allowed, and
         * {@code ?} only in the final {@code ?>}. With no {@code ? < >} inside, parser and filter
         * can't disagree about where it ends.
         */
        private void declaration(char c) throws Exceeded {
            declarationChars++;
            if (declarationChars <= 3) {
                if (c != "xml".charAt(declarationChars - 1)) {
                    throw new Exceeded(Reason.DAMAGED);
                }
            } else if (declarationChars == 4) {
                if (!isXmlSpace(c)) {
                    throw new Exceeded(Reason.DAMAGED);
                }
            } else if (afterQuestionMark) {
                if (c != '>') {
                    throw new Exceeded(Reason.DAMAGED);
                }
                state = State.TEXT;
            } else if (c == '?') {
                if (quote != 0) {
                    throw new Exceeded(Reason.DAMAGED); // no declaration value holds a "?"
                }
                afterQuestionMark = true;
            } else if (!isDeclarationChar(c)) {
                throw new Exceeded(Reason.DAMAGED);
            } else if (c == '"' || c == '\'') {
                if (quote == 0) {
                    quote = c;
                } else if (quote == c) {
                    quote = 0;
                }
            }
        }

        private static boolean isXmlSpace(char c) {
            return c == ' ' || c == '\t' || c == '\r' || c == '\n';
        }

        private static boolean isDeclarationChar(char c) {
            return (c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9')
                    || isXmlSpace(c)
                    || "=\"'.-_:".indexOf(c) >= 0;
        }

        /** Element content: track quotes, end at ">" outside them. */
        private void quoted(char c) {
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                }
                return;
            }
            if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '>') {
                state = State.TEXT;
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

        private final Runnable checkpoint;
        private int sinceCheckpoint;

        CsvLimit(Reader in, Runnable checkpoint) {
            super(in);
            this.checkpoint = checkpoint;
        }

        @Override
        public int read() throws IOException {
            if (++sinceCheckpoint >= CHECKPOINT_CHARS) {
                sinceCheckpoint = 0;
                checkpoint.run();
            }
            int c = super.read();
            if (c >= 0) {
                see((char) c);
            }
            return c;
        }

        @Override
        public int read(char[] buffer, int offset, int length) throws IOException {
            checkpoint.run(); // once per buffer (parsers read a few KB at a time)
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
