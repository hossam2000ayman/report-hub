package dev.hossam.reporthub.ingestion.infra;

import dev.hossam.reporthub.ingestion.domain.RawCell;
import dev.hossam.reporthub.ingestion.domain.RowSink;
import dev.hossam.reporthub.ingestion.domain.UnreadableFileException;
import dev.hossam.reporthub.ingestion.domain.UnreadableFileException.Reason;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.apache.commons.csv.CSVException;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;

/**
 * Streams a CSV (RFC 4180, Apache Commons CSV) one record at a time. BR-02: UTF-8 with or without a
 * BOM; a decoder that refuses bad bytes (instead of replacing them with "?") turns a Windows-1256
 * file into {@code BAD_ENCODING}, never into silently wrong Arabic text.
 */
final class CsvRowReader {

    /** Empty lines are kept so record numbers stay the file's row numbers (D-7). */
    private static final CSVFormat FORMAT =
            CSVFormat.RFC4180.builder().setIgnoreEmptyLines(false).get();

    void read(Path file, RowSink sink) throws UnreadableFileException {
        try (InputStream in = new BufferedInputStream(Files.newInputStream(file), 64 * 1024);
                Reader reader = new ReaderLimits.CsvLimit(utf8(skipBom(in)), sink::checkpoint);
                CSVParser parser = FORMAT.parse(reader)) {
            for (CSVRecord record : parser) {
                if (record.size()
                        > ReaderLimits.MAX_COLUMNS) { // CsvLimit already counts; belt and braces
                    throw new UnreadableFileException(Reason.TOO_MANY_COLUMNS);
                }
                List<RawCell> cells = new ArrayList<>(record.size());
                for (String value : record) {
                    cells.add(RawCell.text(value));
                }
                if (!sink.accept(Math.toIntExact(record.getRecordNumber()), cells)) {
                    return;
                }
            }
        } catch (UncheckedIOException e) {
            throw unreadable(e.getCause());
        } catch (IOException e) {
            throw unreadable(e);
        }
    }

    private static UnreadableFileException unreadable(IOException e) {
        if (e instanceof ReaderLimits.Exceeded exceeded) {
            return new UnreadableFileException(exceeded.reason);
        }
        if (e instanceof CharacterCodingException) {
            return new UnreadableFileException(Reason.BAD_ENCODING);
        }
        if (e instanceof CSVException) { // e.g. a quote that is never closed
            return new UnreadableFileException(Reason.DAMAGED);
        }
        throw new UncheckedIOException(e); // a real I/O failure: a server error, not the user's
    }

    private static Reader utf8(InputStream in) {
        return new InputStreamReader(
                in,
                StandardCharsets.UTF_8
                        .newDecoder()
                        .onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT));
    }

    /** Excel's "CSV UTF-8" starts with the bytes EF BB BF; they aren't part of the header. */
    private static InputStream skipBom(InputStream in) throws IOException {
        in.mark(3);
        byte[] head = in.readNBytes(3);
        boolean bom =
                head.length == 3
                        && (head[0] & 0xFF) == 0xEF
                        && (head[1] & 0xFF) == 0xBB
                        && (head[2] & 0xFF) == 0xBF;
        if (!bom) {
            in.reset();
        }
        return in;
    }
}
