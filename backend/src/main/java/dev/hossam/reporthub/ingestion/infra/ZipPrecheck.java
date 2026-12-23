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
 *   <li>every part is capped at {@link #MAX_PART_BYTES} (and all of them together at {@link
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
            copy = Files.createTempFile("reporthub-xlsx-", ".zip"); // owner-only on POSIX
            copyChecked(zip, entries, types, copy);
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
            if (name.contains("\\")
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
        ZipEntry entry =
                entries.stream()
                        .filter(e -> e.getName().toLowerCase(Locale.ROOT).equals(CONTENT_TYPES))
                        .findFirst()
                        .orElse(null);
        if (entry == null) {
            throw new UnreadableFileException(Reason.DAMAGED);
        }
        byte[] xml;
        try (InputStream in = zip.getInputStream(entry)) {
            xml = readCapped(in, MAX_PART_BYTES);
        }
        Map<String, String> byExtension = new HashMap<>();
        Map<String, String> byPart = new HashMap<>();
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
                                        String uri, String local, String q, Attributes a) {
                                    String type = a.getValue("ContentType");
                                    if (type == null) {
                                        return;
                                    }
                                    type = type.strip();
                                    if (local.equals("Default")
                                            && a.getValue("Extension") != null) {
                                        byExtension.put(
                                                a.getValue("Extension").toLowerCase(Locale.ROOT),
                                                type);
                                    } else if (local.equals("Override")
                                            && a.getValue("PartName") != null) {
                                        String part =
                                                a.getValue("PartName").toLowerCase(Locale.ROOT);
                                        byPart.put(
                                                part.startsWith("/") ? part.substring(1) : part,
                                                type);
                                    }
                                }
                            });
        } catch (SAXException | javax.xml.parsers.ParserConfigurationException e) {
            throw new UnreadableFileException(Reason.DAMAGED);
        }
        return new Types(byExtension, byPart);
    }

    private static void copyChecked(ZipFile zip, List<ZipEntry> entries, Types types, Path copy)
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
                String type = types.of(entry.getName());
                boolean streamed = STREAMED.contains(type) || type.startsWith("image/");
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
