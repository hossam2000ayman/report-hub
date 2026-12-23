package dev.hossam.reporthub.ingestion.infra;

import dev.hossam.reporthub.ingestion.domain.UnreadableFileException;
import dev.hossam.reporthub.ingestion.domain.UnreadableFileException.Reason;
import dev.hossam.reporthub.ingestion.domain.UploadValidator.Format;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;

/**
 * BR-02: the format comes from the file's first bytes <em>and</em> its name; both must agree. Never
 * from the browser's content type, which the client chooses freely.
 */
final class FileTypeDetector {

    private static final byte[] ZIP = {0x50, 0x4B, 0x03, 0x04};

    /** OLE2 container: old .xls, and password-protected .xlsx (encrypted inside OLE2). */
    private static final byte[] OLE2 = {
        (byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1
    };

    /** A text file has no NUL byte; a PDF or image renamed to .csv almost always does. */
    private static final int TEXT_PROBE = 8 * 1024;

    private final XlsxRowReader xlsx;

    FileTypeDetector(XlsxRowReader xlsx) {
        this.xlsx = xlsx;
    }

    Format detect(Path file, String fileName) throws UnreadableFileException {
        Format format = sniff(file, fileName);
        if (format == Format.XLSX) {
            xlsx.checkWorkbook(file); // strict OOXML, macro workbooks, Word files → refused
        }
        return format;
    }

    /** Bytes and name only; an xlsx still needs {@link XlsxRowReader#checkWorkbook}. */
    Format sniff(Path file, String fileName) throws UnreadableFileException {
        byte[] head = firstBytes(file, TEXT_PROBE);
        if (startsWith(head, OLE2)) {
            throw new UnreadableFileException(Reason.OLD_OR_ENCRYPTED);
        }
        boolean zip = startsWith(head, ZIP);
        switch (extension(fileName)) {
            case "xlsx" -> {
                if (!zip) {
                    throw new UnreadableFileException(Reason.WRONG_TYPE);
                }
                return Format.XLSX;
            }
            case "csv" -> {
                if (zip || indexOfNul(head) >= 0) {
                    throw new UnreadableFileException(Reason.WRONG_TYPE);
                }
                return Format.CSV;
            }
            default -> throw new UnreadableFileException(Reason.WRONG_TYPE);
        }
    }

    static String extension(String fileName) {
        if (fileName == null) {
            return "";
        }
        int dot = fileName.lastIndexOf('.');
        return dot < 0 ? "" : fileName.substring(dot + 1).strip().toLowerCase(Locale.ROOT);
    }

    private static byte[] firstBytes(Path file, int max) {
        try (InputStream in = Files.newInputStream(file)) {
            return in.readNBytes(max);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static boolean startsWith(byte[] bytes, byte[] prefix) {
        return bytes.length >= prefix.length
                && Arrays.equals(bytes, 0, prefix.length, prefix, 0, prefix.length);
    }

    private static int indexOfNul(byte[] bytes) {
        for (int i = 0; i < bytes.length; i++) {
            if (bytes[i] == 0) {
                return i;
            }
        }
        return -1;
    }
}
