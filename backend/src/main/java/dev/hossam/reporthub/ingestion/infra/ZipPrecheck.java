package dev.hossam.reporthub.ingestion.infra;

import dev.hossam.reporthub.ingestion.domain.UnreadableFileException;
import dev.hossam.reporthub.ingestion.domain.UnreadableFileException.Reason;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import javax.xml.XMLConstants;
import javax.xml.parsers.SAXParserFactory;
import org.xml.sax.Attributes;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

/**
 * Security review (H1, threat model DoS). Before POI opens an xlsx it parses several parts whole
 * into memory, found through {@code [Content_Types].xml} and the relationships, not by name. So:
 *
 * <ol>
 *   <li>the parts POI always parses whole are capped whatever type they declare: {@code
 *       [Content_Types].xml}, every {@code .rels} (POI picks those by name) and every target of the
 *       root relationships (the workbook, the document properties; an image thumbnail aside), found
 *       by reading {@code _rels/.rels}; the {@code officeDocument} target must be declared as a
 *       workbook, and a {@code .rels} part as relationships;
 *   <li>every other part is capped at {@link #MAX_PART_BYTES} (and all of them together at {@link
 *       #MAX_SMALL_TOTAL}), <em>except</em> the parts whose declared content type is a worksheet,
 *       the shared texts or the styles, which our reader streams with its own caps, and images,
 *       which POI never parses; those are capped at {@link #MAX_STREAMED_PART} each;
 *   <li>names two zip readers could see differently (backslashes, a leading {@code /}, {@code ..},
 *       the same name in another case) are refused;
 *   <li>POI never opens the upload itself: it opens a clean copy holding exactly the entries
 *       checked here, so a crafted archive (a second end record, overlapping entries) can't show
 *       POI's zip reader parts this scan didn't see.
 * </ol>
 *
 * Sizes are counted while actually inflating: the size in a zip header can lie.
 */
final class ZipPrecheck {

    /** A normal workbook has 10–40 parts. */
    static final int MAX_ENTRIES = 1_000;

    /** A real {@code [Content_Types].xml}, {@code .rels} or workbook part is a few KB. */
    static final int MAX_PART_BYTES = 1024 * 1024;

    /** All capped parts together. */
    static final long MAX_SMALL_TOTAL = 4L * 1024 * 1024;

    /** A streamed part (a 50,001-row × 50-column sheet is about 100 MB), as in POI's limit. */
    static final long MAX_STREAMED_PART = PoiSpreadsheetReader.MAX_ZIP_ENTRY_BYTES;

    /**
     * POI's zip-bomb rule (an entry may not inflate to more than 100× its packed size), applied
     * here to the upload itself, because POI only sees our uncompressed copy. Small entries get
     * grace, as in POI.
     */
    static final double MAX_INFLATE_RATIO = 1 / PoiSpreadsheetReader.MIN_INFLATE_RATIO;

    private static final long RATIO_GRACE = 100 * 1024;

    /** Everything the copy may hold. */
    static final long MAX_TOTAL = 2 * MAX_STREAMED_PART;

    private static final String CONTENT_TYPES = "[content_types].xml";
    private static final String ROOT_RELS = "_rels/.rels";
    private static final String CT_NS =
            "http://schemas.openxmlformats.org/package/2006/content-types";
    private static final String RELS_NS =
            "http://schemas.openxmlformats.org/package/2006/relationships";

    /**
     * Excel writes part names in plain ASCII. Anything else (percent escapes, non-ASCII, spaces,
     * control characters) could be read two ways by two parsers, so it is refused.
     */
    private static final java.util.regex.Pattern PLAIN_NAME =
            java.util.regex.Pattern.compile("[A-Za-z0-9._\\-/\\[\\]]+");

    /** A plain part path: no dot segments, no "//", escapes, queries, fragments or schemes. */
    private static final java.util.regex.Pattern PLAIN_TARGET =
            java.util.regex.Pattern.compile("[a-z0-9_\\-]+(/[a-z0-9_\\-]+)*\\.[a-z0-9]+");

    private static final String RELS_TYPE =
            "application/vnd.openxmlformats-package.relationships+xml";
    private static final String WORKBOOK_TYPE = XlsxRowReader.WORKBOOK_TYPE;
    private static final String REL =
            "http://schemas.openxmlformats.org/officeDocument/2006/relationships/";
    private static final String OFFICE_DOCUMENT = REL + "officeDocument";
    private static final String STRICT_OFFICE_DOCUMENT =
            "http://purl.oclc.org/ooxml/officeDocument/relationships/officeDocument";
    private static final String THUMBNAIL =
            "http://schemas.openxmlformats.org/package/2006/relationships/metadata/thumbnail";
    private static final String SML =
            "application/vnd.openxmlformats-officedocument.spreadsheetml.";
    private static final Set<String> STREAMED =
            Set.of(SML + "worksheet+xml", SML + "sharedStrings+xml", SML + "styles+xml");

    private ZipPrecheck() {}

    /** The checked copy POI may open; deleted on close. */
    static final class Checked implements AutoCloseable {
        private final Path copy;

        private Checked(Path copy) {
            this.copy = copy;
        }

        Path path() {
            return copy;
        }

        @Override
        public void close() {
            try {
                Files.deleteIfExists(copy);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    static Checked check(Path file) throws UnreadableFileException {
        Path copy = null;
        try (ZipFile zip = new ZipFile(file.toFile())) {
            List<ZipEntry> entries = entries(zip);
            Types types = contentTypes(zip, entries);
            Set<String> wholeParts = rootTargets(zip, entries, types);
            copy = Files.createTempFile("reporthub-xlsx-", ".zip"); // owner-only on POSIX
            copyChecked(zip, entries, types, wholeParts, copy);
            return new Checked(copy);
        } catch (UnreadableFileException e) {
            delete(copy);
            throw e;
        } catch (IOException | RuntimeException e) {
            delete(copy);
            throw new UnreadableFileException(Reason.DAMAGED);
        }
    }

    private static List<ZipEntry> entries(ZipFile zip) throws UnreadableFileException {
        List<ZipEntry> entries = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements(); ) {
            ZipEntry entry = e.nextElement();
            if (entries.size() == MAX_ENTRIES) {
                throw new UnreadableFileException(Reason.TOO_MUCH_DATA);
            }
            String name = entry.getName();
            if (!PLAIN_NAME.matcher(name).matches()
                    || name.contains("\\")
                    || name.startsWith("/")
                    || name.contains("..")
                    || name.indexOf('\0') >= 0
                    || !seen.add(name.toLowerCase(Locale.ROOT))) {
                throw new UnreadableFileException(Reason.DAMAGED);
            }
            if (!entry.isDirectory()) {
                entries.add(entry);
            }
        }
        return entries;
    }

    /** Default content type by extension, and overrides by part name (both lower case). */
    private record Types(Map<String, String> byExtension, Map<String, String> byPart) {
        String of(String entryName) {
            String name = entryName.toLowerCase(Locale.ROOT);
            String override = byPart.get(name);
            if (override != null) {
                return override;
            }
            int dot = name.lastIndexOf('.');
            return dot < 0 ? "" : byExtension.getOrDefault(name.substring(dot + 1), "");
        }
    }

    private static Types contentTypes(ZipFile zip, List<ZipEntry> entries)
            throws IOException, UnreadableFileException {
        ZipEntry entry = find(entries, CONTENT_TYPES);
        if (entry == null) {
            throw new UnreadableFileException(Reason.DAMAGED);
        }
        byte[] xml;
        try (InputStream in = zip.getInputStream(entry)) {
            xml = readCapped(in, MAX_PART_BYTES);
        }
        Map<String, String> byExtension = new HashMap<>();
        Map<String, String> byPart = new HashMap<>();
        parse(
                xml,
                (ns, local, a) -> {
                    // only the content-types namespace, no duplicates: nothing can mask a part
                    if (!CT_NS.equals(ns)) {
                        throw new UnreadableFileException(Reason.DAMAGED);
                    }
                    if (local.equals("Types")) {
                        return;
                    }
                    String type = a.getValue("ContentType");
                    String extension = a.getValue("Extension");
                    String partName = a.getValue("PartName");
                    if (type == null) {
                        throw new UnreadableFileException(Reason.DAMAGED);
                    }
                    type = type.strip();
                    String old;
                    if (local.equals("Default") && extension != null) {
                        old = byExtension.put(extension.toLowerCase(Locale.ROOT), type);
                    } else if (local.equals("Override") && partName != null) {
                        // "/name" in plain ASCII only: one spelling for POI and for us
                        if (!partName.startsWith("/")
                                || partName.startsWith("//")
                                || !PLAIN_NAME.matcher(partName).matches()) {
                            throw new UnreadableFileException(Reason.DAMAGED);
                        }
                        String part = partName.substring(1).toLowerCase(Locale.ROOT);
                        old = byPart.put(part, type);
                    } else {
                        throw new UnreadableFileException(Reason.DAMAGED);
                    }
                    if (old != null) {
                        throw new UnreadableFileException(Reason.DAMAGED);
                    }
                });
        return new Types(byExtension, byPart);
    }

    /** Throws to refuse the file. */
    private interface ElementHandler {
        void start(String namespace, String localName, Attributes attributes)
                throws UnreadableFileException;
    }

    /** SAX can't carry our checked exception; it travels inside this one. */
    private static final class Refused extends SAXException {
        private final UnreadableFileException reason;

        Refused(UnreadableFileException reason) {
            this.reason = reason;
        }
    }

    /** A small, capped part with a hardened SAX parser (no DTDs, no external entities). */
    private static void parse(byte[] xml, ElementHandler handler) throws UnreadableFileException {
        try {
            SAXParserFactory factory = SAXParserFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.newSAXParser()
                    .parse(
                            new ByteArrayInputStream(xml),
                            new DefaultHandler() {
                                @Override
                                public void startElement(
                                        String uri, String local, String q, Attributes a)
                                        throws SAXException {
                                    try {
                                        handler.start(uri, local, a);
                                    } catch (UnreadableFileException e) {
                                        throw new Refused(e);
                                    }
                                }
                            });
        } catch (Refused e) {
            throw e.reason;
        } catch (SAXException | javax.xml.parsers.ParserConfigurationException | IOException e) {
            throw new UnreadableFileException(Reason.DAMAGED);
        }
    }

    /**
     * The targets of {@code _rels/.rels} (lower case, no leading "/"), which POI parses whole; the
     * thumbnail image aside.
     */
    private static Set<String> rootTargets(ZipFile zip, List<ZipEntry> entries, Types types)
            throws IOException, UnreadableFileException {
        ZipEntry entry = find(entries, ROOT_RELS);
        if (entry == null) {
            throw new UnreadableFileException(Reason.DAMAGED);
        }
        byte[] xml;
        try (InputStream in = zip.getInputStream(entry)) {
            xml = readCapped(in, MAX_PART_BYTES);
        }
        Set<String> names = new HashSet<>();
        entries.forEach(e -> names.add(e.getName().toLowerCase(Locale.ROOT)));
        Set<String> targets = new HashSet<>();
        List<String> workbooks = new ArrayList<>();
        boolean[] strict = {false};
        parse(
                xml,
                (ns, local, a) -> {
                    if (!RELS_NS.equals(ns)) {
                        throw new UnreadableFileException(Reason.DAMAGED);
                    }
                    if (local.equals("Relationships")) {
                        return;
                    }
                    String rawTarget = a.getValue("Target");
                    if (!local.equals("Relationship") || rawTarget == null) {
                        throw new UnreadableFileException(Reason.DAMAGED);
                    }
                    String type = a.getValue("Type") == null ? "" : a.getValue("Type").strip();
                    if (type.equals(STRICT_OFFICE_DOCUMENT)) {
                        strict[0] = true;
                        return;
                    }
                    if (a.getValue("TargetMode") != null
                            && !"Internal".equals(a.getValue("TargetMode"))) {
                        throw new UnreadableFileException(Reason.DAMAGED); // nothing external
                    }
                    String target = rawTarget.strip().toLowerCase(Locale.ROOT);
                    target = target.startsWith("/") ? target.substring(1) : target;
                    // only plain paths that name an entry: POI can't resolve them differently
                    if (!PLAIN_TARGET.matcher(target).matches() || !names.contains(target)) {
                        throw new UnreadableFileException(Reason.DAMAGED);
                    }
                    if (type.equals(OFFICE_DOCUMENT)) {
                        workbooks.add(target);
                    }
                    if (!type.equals(THUMBNAIL)) {
                        targets.add(target);
                    }
                });
        if (strict[0]) {
            throw new UnreadableFileException(Reason.STRICT_OOXML); // the hint users need
        }
        if (workbooks.size() != 1 || !WORKBOOK_TYPE.equals(types.of(workbooks.getFirst()))) {
            throw new UnreadableFileException(Reason.WRONG_TYPE); // not a normal workbook
        }
        return targets;
    }

    private static ZipEntry find(List<ZipEntry> entries, String lowerName) {
        return entries.stream()
                .filter(e -> e.getName().toLowerCase(Locale.ROOT).equals(lowerName))
                .findFirst()
                .orElse(null);
    }

    /** True for the parts POI parses whole, whatever content type they declare. */
    private static boolean parsedWhole(String lowerName, Set<String> rootTargets) {
        return lowerName.equals(CONTENT_TYPES)
                || lowerName.endsWith(".rels")
                || lowerName.contains("_rels/")
                || rootTargets.contains(lowerName);
    }

    private static void copyChecked(
            ZipFile zip, List<ZipEntry> entries, Types types, Set<String> wholeParts, Path copy)
            throws IOException, UnreadableFileException {
        long small = 0;
        long total = 0;
        byte[] buffer = new byte[64 * 1024];
        try (OutputStream file = Files.newOutputStream(copy);
                ZipOutputStream out = new ZipOutputStream(file)) {
            // no compression: the copy lives for one read, and deflating it again would cost
            // seconds on a 10 MB upload (NFR-02)
            out.setLevel(Deflater.NO_COMPRESSION);
            for (ZipEntry entry : entries) {
                String name = entry.getName().toLowerCase(Locale.ROOT);
                String type = types.of(entry.getName());
                if (name.endsWith(".rels") && !RELS_TYPE.equals(type)) {
                    throw new UnreadableFileException(Reason.DAMAGED);
                }
                // a declared type never lifts the cap off a part POI parses whole (review H1)
                boolean streamed =
                        !parsedWhole(name, wholeParts)
                                && (STREAMED.contains(type) || type.startsWith("image/"));
                long cap = streamed ? MAX_STREAMED_PART : MAX_PART_BYTES;
                long packed = Math.max(1, entry.getCompressedSize());
                out.putNextEntry(new ZipEntry(entry.getName()));
                long size = 0;
                try (InputStream in = zip.getInputStream(entry)) {
                    for (int n = in.read(buffer); n >= 0; n = in.read(buffer)) {
                        size += n;
                        total += n;
                        if (!streamed) {
                            small += n;
                        }
                        if (size > cap || small > MAX_SMALL_TOTAL || total > MAX_TOTAL) {
                            throw new UnreadableFileException(Reason.TOO_MUCH_DATA);
                        }
                        if (size > RATIO_GRACE && size > packed * MAX_INFLATE_RATIO) {
                            throw new UnreadableFileException(Reason.TOO_MUCH_DATA); // zip bomb
                        }
                        out.write(buffer, 0, n);
                    }
                }
                out.closeEntry();
            }
        } catch (ZipException e) {
            throw new UnreadableFileException(Reason.DAMAGED);
        }
    }

    private static byte[] readCapped(InputStream in, int cap)
            throws IOException, UnreadableFileException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        for (int n = in.read(buffer); n >= 0; n = in.read(buffer)) {
            if (out.size() + n > cap) {
                throw new UnreadableFileException(Reason.TOO_MUCH_DATA);
            }
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }

    private static void delete(Path copy) {
        if (copy != null) {
            try {
                Files.deleteIfExists(copy);
            } catch (IOException e) {
                // best effort; the temp folder is cleaned by the OS
            }
        }
    }
}
