package dev.hossam.reporthub.ingestion.infra;

import dev.hossam.reporthub.ingestion.domain.UnreadableFileException;
import dev.hossam.reporthub.ingestion.domain.UnreadableFileException.Reason;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

/**
 * Security review (H1, threat model DoS): before POI opens an xlsx it parses some parts whole into
 * memory ({@code [Content_Types].xml}, every {@code .rels}, the workbook and document properties).
 * POI's own guard allows 128 MB per part at a 100× inflate ratio, so a crafted part that barely
 * compresses could still exhaust the heap before any streaming cap applies. This scan runs first:
 * at most {@link #MAX_ENTRIES} parts, and each eagerly parsed part at most {@link #MAX_META_BYTES},
 * counted while actually inflating (the size in the zip header can lie). The worksheet, shared
 * texts and styles are streamed with their own caps, so they aren't limited here.
 */
final class ZipPrecheck {

    /** A normal workbook has 10–40 parts. */
    static final int MAX_ENTRIES = 1_000;

    /** A real {@code [Content_Types].xml} or {@code .rels} is a few KB. */
    static final int MAX_META_BYTES = 1024 * 1024;

    private ZipPrecheck() {}

    static void check(Path file) throws UnreadableFileException {
        try (ZipFile zip = new ZipFile(file.toFile())) {
            int count = 0;
            byte[] buffer = new byte[8192];
            for (Enumeration<? extends ZipEntry> entries = zip.entries();
                    entries.hasMoreElements(); ) {
                ZipEntry entry = entries.nextElement();
                if (++count > MAX_ENTRIES) {
                    throw new UnreadableFileException(Reason.TOO_MUCH_DATA);
                }
                if (parsedWhole(entry.getName())) {
                    long inflated = 0;
                    try (InputStream in = zip.getInputStream(entry)) {
                        for (int n = in.read(buffer); n >= 0; n = in.read(buffer)) {
                            inflated += n;
                            if (inflated > MAX_META_BYTES) {
                                throw new UnreadableFileException(Reason.TOO_MUCH_DATA);
                            }
                        }
                    }
                }
            }
        } catch (ZipException e) {
            throw new UnreadableFileException(Reason.DAMAGED);
        } catch (IOException e) {
            throw new UnreadableFileException(Reason.DAMAGED);
        }
    }

    /** Parts that POI reads into a DOM / XMLBeans tree instead of streaming. */
    private static boolean parsedWhole(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.equals("[content_types].xml")
                || n.endsWith(".rels")
                || n.equals("xl/workbook.xml")
                || n.startsWith("docprops/");
    }
}
