package dev.hossam.reporthub.ingestion.infra;

import dev.hossam.reporthub.ingestion.domain.RawCell;
import dev.hossam.reporthub.ingestion.domain.RowSink;
import dev.hossam.reporthub.ingestion.domain.UnreadableFileException;
import dev.hossam.reporthub.ingestion.domain.UnreadableFileException.Reason;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PushbackReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import javax.xml.parsers.ParserConfigurationException;
import org.apache.poi.ooxml.POIXMLException;
import org.apache.poi.openxml4j.exceptions.NotOfficeXmlFileException;
import org.apache.poi.openxml4j.exceptions.OpenXML4JException;
import org.apache.poi.openxml4j.exceptions.OpenXML4JRuntimeException;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.openxml4j.opc.PackageAccess;
import org.apache.poi.ss.usermodel.BuiltinFormats;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.util.XMLHelper;
import org.apache.poi.xssf.eventusermodel.XSSFReader;
import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.XMLReader;
import org.xml.sax.helpers.DefaultHandler;

/**
 * Streams the first worksheet of an {@code .xlsx} (architecture: "Excel parsing must stream").
 *
 * <p>It never builds POI's in-memory workbook ({@code XSSFWorkbook} holds every cell and runs out
 * of memory on big files), nor POI's shared-strings or styles tables: small SAX handlers read only
 * what an upload needs, with hard caps, so a crafted file can't exhaust memory. XML is read with
 * POI's hardened parser (no DTDs, no external entities). Zip bombs are stopped by POI's {@code
 * ZipSecureFile} limits, set in {@link PoiSpreadsheetReader}, and the parts POI parses whole are
 * capped by {@link ZipPrecheck} first.
 */
final class XlsxRowReader {

    static final String WORKBOOK_TYPE =
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml";

    /** Excel's column limit (XFD): a cell reference beyond it is malformed. */
    static final int EXCEL_COLUMNS = 16_384;

    /** Excel's limit on the length of a number format. */
    static final int MAX_FORMAT_CODE = 255;

    /** Excel's limit on cell formats. */
    static final int MAX_STYLES = 65_536;

    private final int maxSharedStrings;
    private final long maxSharedStringChars;

    /**
     * @param maxSharedStrings unique texts held in memory at most (a 50,000-row file rarely needs
     *     more than a few thousand)
     * @param maxSharedStringChars their characters at most
     */
    XlsxRowReader(int maxSharedStrings, long maxSharedStringChars) {
        this.maxSharedStrings = maxSharedStrings;
        this.maxSharedStringChars = maxSharedStringChars;
    }

    /** Refuses files that are ZIPs but not a normal workbook: strict OOXML, .xlsm, .docx... */
    void checkWorkbook(Path file) throws UnreadableFileException {
        try (ZipPrecheck.Checked checked = prepare(file)) {
            // checked and a workbook: nothing more to do
        }
    }

    /**
     * The checked copy (security review H1) of a real workbook, to read as often as needed; the
     * caller closes it (that deletes the copy).
     */
    ZipPrecheck.Checked prepare(Path file) throws UnreadableFileException {
        ZipPrecheck.Checked checked = ZipPrecheck.check(file);
        try {
            OPCPackage pkg = open(checked.path());
            try {
                requireWorkbook(pkg);
            } finally {
                pkg.revert();
            }
            return checked;
        } catch (UnreadableFileException | RuntimeException e) {
            checked.close();
            throw e;
        }
    }

    /** POI only ever opens the checked copy (security review H1, {@link ZipPrecheck}). */
    void read(Path file, RowSink sink) throws UnreadableFileException {
        try (ZipPrecheck.Checked checked = ZipPrecheck.check(file)) {
            readChecked(checked.path(), sink);
        }
    }

    /** Reads a copy made by {@link #prepare}. */
    void readChecked(Path file, RowSink sink) throws UnreadableFileException {
        OPCPackage pkg = open(file);
        try {
            requireWorkbook(pkg);
            XSSFReader reader = new XSSFReader(pkg);
            Runnable checkpoint = sink::checkpoint;
            boolean date1904 = date1904(reader, checkpoint);
            List<String> strings = sharedStrings(reader, checkpoint);
            boolean[] dateStyles = dateStyles(reader, checkpoint);
            Iterator<InputStream> sheets = reader.getSheetsData(); // in workbook order (BR-02)
            if (!sheets.hasNext()) {
                return; // no sheet: the validator reports every header as missing
            }
            try (InputStream sheet = sheets.next()) {
                parse(checkpoint, sheet, new SheetHandler(sink, strings, dateStyles, date1904));
            } catch (Stop stop) {
                // the sink has seen enough rows
            }
        } catch (IOException e) {
            if (exceeded(e) != null) {
                throw new UnreadableFileException(exceeded(e));
            }
            if (e instanceof CharacterCodingException) {
                throw new UnreadableFileException(Reason.DAMAGED); // a part that isn't UTF-8
            }
            if (isZipBomb(e)) {
                throw new UnreadableFileException(Reason.TOO_MUCH_DATA);
            }
            throw new UncheckedIOException(e);
        } catch (OpenXML4JException | POIXMLException | OpenXML4JRuntimeException e) {
            throw new UnreadableFileException(isZipBomb(e) ? Reason.TOO_MUCH_DATA : Reason.DAMAGED);
        } catch (SAXException e) {
            if (exceeded(e) != null) {
                throw new UnreadableFileException(exceeded(e));
            }
            if (isZipBomb(e)) {
                throw new UnreadableFileException(Reason.TOO_MUCH_DATA);
            }
            throw e instanceof Limit limit
                    ? new UnreadableFileException(limit.reason)
                    : new UnreadableFileException(Reason.DAMAGED);
        } finally {
            pkg.revert(); // read-only: close without writing anything back
        }
    }

    private static OPCPackage open(Path file) throws UnreadableFileException {
        try {
            return OPCPackage.open(file.toFile(), PackageAccess.READ);
        } catch (org.apache.poi.openxml4j.exceptions.InvalidFormatException
                | NotOfficeXmlFileException
                | OpenXML4JRuntimeException
                | POIXMLException e) {
            throw new UnreadableFileException(Reason.DAMAGED);
        }
    }

    private static void requireWorkbook(OPCPackage pkg) throws UnreadableFileException {
        if (pkg.isStrictOoxmlFormat()) {
            throw new UnreadableFileException(Reason.STRICT_OOXML);
        }
        if (pkg.getPartsByContentType(WORKBOOK_TYPE).isEmpty()) {
            throw new UnreadableFileException(Reason.WRONG_TYPE);
        }
    }

    /**
     * POI reports an entry that inflates too much as an IOException saying "Zip bomb detected",
     * sometimes wrapped by the XML parser or the package reader.
     */
    /** The reader limit hit somewhere in the cause chain, or {@code null}. */
    private static Reason exceeded(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof ReaderLimits.Exceeded limit) {
                return limit.reason;
            }
        }
        return null;
    }

    static boolean isZipBomb(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            String message = t.getMessage();
            if (message != null
                    && message.toLowerCase(java.util.Locale.ROOT).contains("zip bomb")) {
                return true;
            }
        }
        return false;
    }

    private static void parse(Runnable checkpoint, InputStream xml, DefaultHandler handler)
            throws IOException, SAXException {
        XMLReader parser;
        try {
            parser = XMLHelper.newXMLReader();
        } catch (ParserConfigurationException e) {
            throw new IllegalStateException("No secure XML parser available", e);
        }
        parser.setContentHandler(handler);
        // Excel writes every part as UTF-8. Decoding it ourselves, strictly, means the parser gets
        // characters, can't switch to another encoding the part claims (e.g. UTF-16), and sees
        // exactly what the tag limit counted. Anything that isn't valid UTF-8 is refused.
        Reader text =
                new InputStreamReader(
                        xml,
                        StandardCharsets.UTF_8
                                .newDecoder()
                                .onMalformedInput(CodingErrorAction.REPORT)
                                .onUnmappableCharacter(CodingErrorAction.REPORT));
        InputSource source =
                new InputSource(new ReaderLimits.XmlTagLimit(withoutBom(text), checkpoint));
        parser.parse(source);
    }

    /**
     * A UTF-8 byte order mark decodes to U+FEFF, which isn't allowed before the XML declaration.
     */
    private static Reader withoutBom(Reader text) throws IOException {
        PushbackReader in = new PushbackReader(text, 1);
        int first = in.read();
        if (first >= 0 && first != '\uFEFF') {
            in.unread(first);
        }
        return in;
    }

    private static String name(String localName, String qName) {
        if (localName != null && !localName.isEmpty()) {
            return localName;
        }
        int colon = qName.indexOf(':');
        return colon < 0 ? qName : qName.substring(colon + 1);
    }

    // ---- workbook.xml: the 1904 date system (old Mac workbooks) ----

    private static boolean date1904(XSSFReader reader, Runnable checkpoint)
            throws IOException, SAXException, OpenXML4JException {
        boolean[] flag = {false};
        try (InputStream xml = reader.getWorkbookData()) {
            parse(
                    checkpoint,
                    xml,
                    new DefaultHandler() {
                        @Override
                        public void startElement(
                                String uri, String local, String qName, Attributes attrs)
                                throws SAXException {
                            if ("workbookPr".equals(name(local, qName))) {
                                String value = attrs.getValue("date1904");
                                flag[0] = "1".equals(value) || "true".equalsIgnoreCase(value);
                                throw new Stop(); // nothing else needed from this part
                            }
                            if ("sheets".equals(name(local, qName))) {
                                throw new Stop(); // workbookPr comes before sheets, or not at all
                            }
                        }
                    });
        } catch (Stop stop) {
            // done
        }
        return flag[0];
    }

    // ---- sharedStrings.xml: the texts that string cells point to ----

    private List<String> sharedStrings(XSSFReader reader, Runnable checkpoint)
            throws IOException, SAXException {
        InputStream xml;
        try {
            xml = reader.getSharedStringsData();
        } catch (org.apache.poi.openxml4j.exceptions.InvalidFormatException | POIXMLException e) {
            return List.of();
        }
        if (xml == null) {
            return List.of(); // a workbook with numbers only has no shared strings
        }
        SharedStringsHandler handler =
                new SharedStringsHandler(maxSharedStrings, maxSharedStringChars);
        try (xml) {
            parse(checkpoint, xml, handler);
        }
        return handler.strings;
    }

    private static final class SharedStringsHandler extends DefaultHandler {
        private final int maxCount;
        private final long maxChars;
        private final List<String> strings = new ArrayList<>();
        private final StringBuilder text = new StringBuilder();
        private long totalChars;
        private boolean inText;
        private boolean inPhonetic;

        SharedStringsHandler(int maxCount, long maxChars) {
            this.maxCount = maxCount;
            this.maxChars = maxChars;
        }

        @Override
        public void startElement(String uri, String local, String qName, Attributes attrs) {
            switch (name(local, qName)) {
                case "si" -> text.setLength(0);
                case "rPh" -> inPhonetic = true; // reading hints for Japanese, not cell text
                case "t" -> inText = !inPhonetic;
                default -> {}
            }
        }

        @Override
        public void characters(char[] ch, int start, int length) {
            if (inText) {
                appendCapped(text, ch, start, length);
            }
        }

        @Override
        public void endElement(String uri, String local, String qName) throws SAXException {
            switch (name(local, qName)) {
                case "t" -> inText = false;
                case "rPh" -> inPhonetic = false;
                case "si" -> {
                    totalChars += text.length();
                    if (strings.size() >= maxCount || totalChars > maxChars) {
                        throw new Limit(Reason.TOO_MUCH_DATA);
                    }
                    strings.add(text.toString());
                }
                default -> {}
            }
        }
    }

    // ---- styles.xml: which cell formats are dates ----

    private static boolean[] dateStyles(XSSFReader reader, Runnable checkpoint)
            throws IOException, SAXException {
        InputStream xml;
        try {
            xml = reader.getStylesData();
        } catch (org.apache.poi.openxml4j.exceptions.InvalidFormatException | POIXMLException e) {
            return new boolean[0];
        }
        if (xml == null) {
            return new boolean[0];
        }
        StylesHandler handler = new StylesHandler();
        try (xml) {
            parse(checkpoint, xml, handler);
        }
        boolean[] dates = new boolean[handler.formatIds.size()];
        for (int i = 0; i < dates.length; i++) {
            int id = handler.formatIds.get(i);
            String code =
                    handler.customFormats.getOrDefault(id, BuiltinFormats.getBuiltinFormat(id));
            dates[i] = DateUtil.isADateFormat(id, code);
        }
        return dates;
    }

    private static final class StylesHandler extends DefaultHandler {
        private final Map<Integer, String> customFormats = new HashMap<>();
        private final List<Integer> formatIds = new ArrayList<>();
        private boolean inCellXfs;

        @Override
        public void startElement(String uri, String local, String qName, Attributes attrs)
                throws SAXException {
            switch (name(local, qName)) {
                case "numFmt" -> {
                    Integer id = integer(attrs.getValue("numFmtId"));
                    String code = attrs.getValue("formatCode");
                    if (id != null
                            && code != null
                            && code.length() <= MAX_FORMAT_CODE
                            && customFormats.size() < MAX_STYLES) {
                        customFormats.put(id, code);
                    }
                }
                case "cellXfs" -> inCellXfs = true;
                case "xf" -> {
                    if (inCellXfs) {
                        if (formatIds.size() >= MAX_STYLES) {
                            throw new Limit(Reason.DAMAGED);
                        }
                        Integer id = integer(attrs.getValue("numFmtId"));
                        formatIds.add(id == null ? 0 : id);
                    }
                }
                default -> {}
            }
        }

        @Override
        public void endElement(String uri, String local, String qName) {
            if ("cellXfs".equals(name(local, qName))) {
                inCellXfs = false;
            }
        }
    }

    // ---- the worksheet: rows of cells ----

    private static final class SheetHandler extends DefaultHandler {
        private final RowSink sink;
        private final List<String> strings;
        private final boolean[] dateStyles;
        private final boolean date1904;

        private final List<RawCell> cells = new ArrayList<>();
        private final StringBuilder value = new StringBuilder();
        private int rowNo;
        private int rowsRead;
        private int column = -1;
        private String type;
        private int style;
        private boolean hasValue;
        private boolean inValue;
        private boolean inInline;
        private boolean inText;
        private boolean inPhonetic;

        SheetHandler(RowSink sink, List<String> strings, boolean[] dateStyles, boolean date1904) {
            this.sink = sink;
            this.strings = strings;
            this.dateStyles = dateStyles;
            this.date1904 = date1904;
        }

        @Override
        public void startElement(String uri, String local, String qName, Attributes attrs)
                throws SAXException {
            switch (name(local, qName)) {
                case "row" -> {
                    if (++rowsRead > ReaderLimits.MAX_ROWS_READ) {
                        throw new Limit(Reason.DAMAGED); // more rows than Excel itself allows
                    }
                    Integer r = integer(attrs.getValue("r"));
                    int next =
                            r != null ? r : rowNo + 1; // "r" is optional; then rows are consecutive
                    if (next <= rowNo) {
                        // Excel writes rows in order, each once; a repeat would also collide in
                        // storage
                        throw new Limit(Reason.DAMAGED);
                    }
                    rowNo = next;
                    cells.clear();
                    column = -1;
                }
                case "c" -> {
                    String ref = attrs.getValue("r");
                    int next = ref != null ? columnIndex(ref) : column + 1;
                    // Excel writes a row's cells left to right, each once: so a row holds at most
                    // 16,384 cell elements, and a repeat can't make a row cost more
                    if (next < 0 || next <= column || next >= EXCEL_COLUMNS) {
                        throw new Limit(Reason.DAMAGED);
                    }
                    column = next;
                    String t = attrs.getValue("t");
                    type = t == null ? "n" : t;
                    Integer s = integer(attrs.getValue("s"));
                    style = s == null ? 0 : s;
                    value.setLength(0);
                    hasValue = false;
                }
                case "v" -> {
                    inValue = true;
                    hasValue = true;
                }
                case "is" -> {
                    inInline = true;
                    hasValue = true;
                }
                case "rPh" -> inPhonetic = true;
                case "t" -> inText = inInline && !inPhonetic;
                default -> {}
            }
        }

        @Override
        public void characters(char[] ch, int start, int length) {
            if (inValue || inText) {
                appendCapped(value, ch, start, length);
            }
        }

        @Override
        public void endElement(String uri, String local, String qName) throws SAXException {
            switch (name(local, qName)) {
                case "v" -> inValue = false;
                case "t" -> inText = false;
                case "rPh" -> inPhonetic = false;
                case "is" -> inInline = false;
                case "c" -> place(cell());
                case "row" -> {
                    if (!sink.accept(rowNo, Collections.unmodifiableList(new ArrayList<>(cells)))) {
                        throw new Stop();
                    }
                }
                default -> {}
            }
        }

        /**
         * Puts a cell at its column. Cells without a value aren't placed (formatting only), so a
         * styled cell far to the right costs nothing; a value there is refused.
         */
        private void place(RawCell cell) throws SAXException {
            if (cell == null) {
                return;
            }
            if (column >= ReaderLimits.MAX_COLUMNS) {
                throw new Limit(Reason.TOO_MANY_COLUMNS);
            }
            while (cells.size() <= column) {
                cells.add(null);
            }
            cells.set(column, cell);
        }

        /** The cell as the user meant it; a formula gives its cached result (spec §2). */
        private RawCell cell() throws SAXException {
            if (!hasValue) {
                return null; // formatted but empty, or a formula never calculated
            }
            String v = value.toString();
            return switch (type) {
                case "s" -> {
                    Integer index = integer(v.strip());
                    if (index == null || index < 0 || index >= strings.size()) {
                        throw new Limit(Reason.DAMAGED);
                    }
                    yield RawCell.text(strings.get(index));
                }
                case "inlineStr", "str", "e" -> RawCell.text(v); // "e": #DIV/0! etc. as written
                case "b" -> RawCell.text("1".equals(v.strip()) ? "TRUE" : "FALSE");
                case "d" -> isoDate(v);
                default -> number(v);
            };
        }

        private RawCell number(String v) {
            if (v.isBlank()) {
                return null;
            }
            if (style >= 0 && style < dateStyles.length && dateStyles[style]) {
                try {
                    double serial = Double.parseDouble(v.strip());
                    if (DateUtil.isValidExcelDate(serial)) {
                        return RawCell.date(
                                DateUtil.getLocalDateTime(serial, date1904).toLocalDate());
                    }
                } catch (NumberFormatException e) {
                    return RawCell.text(v);
                }
            }
            return RawCell.numeric(v);
        }

        private static RawCell isoDate(String v) {
            String s = v.strip();
            try {
                return RawCell.date(LocalDate.parse(s.length() >= 10 ? s.substring(0, 10) : s));
            } catch (DateTimeParseException e) {
                return RawCell.text(v);
            }
        }
    }

    /** "C12" → 2. */
    static int columnIndex(String ref) {
        int index = 0;
        int i = 0;
        while (i < ref.length() && Character.isLetter(ref.charAt(i))) {
            char c = Character.toUpperCase(ref.charAt(i));
            if (c < 'A' || c > 'Z') {
                return -1;
            }
            index = index * 26 + (c - 'A' + 1);
            if (index > EXCEL_COLUMNS) {
                return -1;
            }
            i++;
        }
        return i == 0 ? -1 : index - 1;
    }

    private static void appendCapped(StringBuilder target, char[] ch, int start, int length) {
        int room = ReaderLimits.MAX_CELL_CHARS + 1 - target.length(); // one more: still "too long"
        if (room > 0) {
            target.append(ch, start, Math.min(room, length));
        }
    }

    private static Integer integer(String s) {
        if (s == null) {
            return null;
        }
        try {
            return Integer.valueOf(s.strip());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Ends a SAX parse early on purpose. */
    private static final class Stop extends SAXException {
        Stop() {
            super("stop");
        }

        @Override
        public synchronized Throwable fillInStackTrace() {
            return this;
        }
    }

    /** A cap was hit while parsing. */
    private static final class Limit extends SAXException {
        private final Reason reason;

        Limit(Reason reason) {
            super(reason.name());
            this.reason = reason;
        }
    }
}
