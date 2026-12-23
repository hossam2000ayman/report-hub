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
     * Largest uncompressed part of an xlsx. Measured: a 9.4 MB, 50,000-row workbook has a 46 MB
     * sheet, and the largest valid sheet (50,001 rows × 50 columns) is about 100 MB. POI's default
     * (4 GB) would let a crafted file keep the CPU busy for minutes. Memory doesn't grow with it:
     * the sheet is streamed and tags are capped ({@link ReaderLimits#MAX_XML_TAG_BYTES}).
     */
    static final long MAX_ZIP_ENTRY_BYTES = 128L * 1024 * 1024;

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
    public Prepared prepare(Path file, String fileName) throws UnreadableFileException {
        Format format = detector.sniff(file, fileName);
        if (format == Format.CSV) {
            return new Prepared() {
                @Override
                public Format format() {
                    return Format.CSV;
                }

                @Override
                public void read(RowSink sink) throws UnreadableFileException {
                    csv.read(file, sink);
                }

                @Override
                public void close() {}
            };
        }
        ZipPrecheck.Checked checked = xlsx.prepare(file); // one checked copy for both passes
        return new Prepared() {
            @Override
            public Format format() {
                return Format.XLSX;
            }

            @Override
            public void read(RowSink sink) throws UnreadableFileException {
                xlsx.readChecked(checked.path(), sink);
            }

            @Override
            public void close() {
                checked.close();
            }
        };
    }

    @Override
    public void read(Path file, Format format, RowSink sink) throws UnreadableFileException {
        switch (format) {
            case XLSX -> xlsx.read(file, sink);
            case CSV -> csv.read(file, sink);
        }
    }
}
