package dev.hossam.reporthub.ingestion.infra;

import dev.hossam.reporthub.ingestion.domain.RowSink;
import dev.hossam.reporthub.ingestion.domain.SpreadsheetReader;
import dev.hossam.reporthub.ingestion.domain.UnreadableFileException;
import dev.hossam.reporthub.ingestion.domain.UploadValidator.Format;
import java.nio.file.Path;
import org.apache.poi.openxml4j.util.ZipSecureFile;
import org.springframework.stereotype.Component;

/**
 * The upload readers (threat model: DoS). Memory stays bounded whatever a file holds: xlsx and CSV
 * are streamed; xlsx shared texts are capped; zip entries that inflate too much are refused.
 */
@Component
public class PoiSpreadsheetReader implements SpreadsheetReader {

    /**
     * Largest uncompressed part of an xlsx. A real 10 MB workbook unpacks to well under this; POI's
     * default (4 GB) would let a crafted file keep the CPU busy for minutes.
     */
    static final long MAX_ZIP_ENTRY_BYTES = 256L * 1024 * 1024;

    /** An entry may not unpack to more than 100× its packed size (POI's default ratio, kept). */
    static final double MIN_INFLATE_RATIO = 0.01;

    /** Unique texts of one workbook held in memory, and their characters (about 50 MB at most). */
    static final int MAX_SHARED_STRINGS = 500_000;

    static final long MAX_SHARED_STRING_CHARS = 10_000_000;

    private final FileTypeDetector detector;
    private final XlsxRowReader xlsx;
    private final CsvRowReader csv = new CsvRowReader();

    public PoiSpreadsheetReader() {
        ZipSecureFile.setMaxEntrySize(MAX_ZIP_ENTRY_BYTES);
        ZipSecureFile.setMinInflateRatio(MIN_INFLATE_RATIO);
        this.xlsx = new XlsxRowReader(MAX_SHARED_STRINGS, MAX_SHARED_STRING_CHARS);
        this.detector = new FileTypeDetector(xlsx);
    }

    @Override
    public Format detect(Path file, String fileName) throws UnreadableFileException {
        return detector.detect(file, fileName);
    }

    @Override
    public void read(Path file, Format format, RowSink sink) throws UnreadableFileException {
        switch (format) {
            case XLSX -> xlsx.read(file, sink);
            case CSV -> csv.read(file, sink);
        }
    }
}
