package dev.hossam.reporthub.ingestion.infra;

import static org.assertj.core.api.Assertions.assertThat;

import dev.hossam.reporthub.datasets.domain.ColumnType;
import dev.hossam.reporthub.datasets.domain.TemplateColumn;
import dev.hossam.reporthub.ingestion.TestSpreadsheets;
import dev.hossam.reporthub.ingestion.domain.SpreadsheetReader;
import dev.hossam.reporthub.ingestion.domain.UploadReport;
import dev.hossam.reporthub.ingestion.domain.UploadValidator;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * NFR-02 / threat model (DoS): the biggest allowed upload, a 10 MB xlsx with 50,000 rows, is read
 * and validated twice (pass 1 and pass 2, spec D-2) in under 10 s with a 384 MB heap. Runs in the
 * {@code memoryTest} Gradle task (part of {@code check}, so CI runs it), which sets {@code
 * -Xmx384m}.
 */
@Tag("memory")
class UploadMemoryTest {

    private static final int ROWS = 50_000;
    private static final int NUMBERS = 18;
    private static final int TEXTS = 3;
    private static final long TEN_MB = 10L * 1024 * 1024;

    @TempDir Path dir;

    @Test
    void NFR02_tenMbXlsxValidatedUnder10sWith384mHeap() throws Exception {
        assertThat(Runtime.getRuntime().maxMemory()).isLessThanOrEqualTo(400L * 1024 * 1024);
        Path file = dir.resolve("big.xlsx");
        TestSpreadsheets.bigXlsx(file, ROWS, NUMBERS, TEXTS);
        long size = Files.size(file);
        System.out.printf("big.xlsx: %,d bytes%n", size);
        assertThat(size).isBetween(TEN_MB * 85 / 100, TEN_MB); // as big as an upload may be
        long largestPart;
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(file.toFile())) {
            largestPart =
                    zip.stream().mapToLong(java.util.zip.ZipEntry::getSize).max().orElseThrow();
        }
        System.out.printf("largest unpacked part: %,d bytes%n", largestPart);

        PoiSpreadsheetReader reader = new PoiSpreadsheetReader();
        long start = System.nanoTime();
        UploadReport first;
        UploadReport second;
        // as UploadService does: detect and check once, then both passes (security review H1)
        try (SpreadsheetReader.Prepared prepared = reader.prepare(file, "big.xlsx")) {
            first = pass(prepared);
            second = pass(prepared);
        }
        Duration took = Duration.ofNanos(System.nanoTime() - start);
        long peak =
                ManagementFactory.getMemoryPoolMXBeans().stream()
                        .filter(pool -> pool.getType() == java.lang.management.MemoryType.HEAP)
                        .mapToLong(pool -> pool.getPeakUsage().getUsed())
                        .sum();
        System.out.printf("two passes: %d ms, peak heap pools: %,d bytes%n", took.toMillis(), peak);

        assertThat(first.errors()).isEmpty();
        assertThat(first.rowCount()).isEqualTo(ROWS);
        assertThat(second.rowCount()).isEqualTo(ROWS);
        assertThat(took).isLessThan(Duration.ofSeconds(10));
    }

    private static UploadReport pass(SpreadsheetReader.Prepared prepared) throws Exception {
        UploadValidator validator =
                new UploadValidator(columns(), YearMonth.of(2026, 10), UploadValidator.Format.XLSX);
        prepared.read((rowNo, cells) -> {
            validator.accept(rowNo, cells);
            return !validator.stopped();
        });
        return validator.finish();
    }

    private static List<TemplateColumn> columns() {
        List<TemplateColumn> columns = new ArrayList<>();
        columns.add(
                new TemplateColumn(
                        null, "date", "Date", "التاريخ", ColumnType.DATE, true, null, null, null));
        for (int c = 0; c < NUMBERS; c++) {
            columns.add(
                    new TemplateColumn(
                            null,
                            "n" + c,
                            "N" + c,
                            "ر" + c,
                            ColumnType.NUMBER,
                            true,
                            null,
                            null,
                            null));
        }
        for (int c = 0; c < TEXTS; c++) {
            columns.add(
                    new TemplateColumn(
                            null,
                            "t" + c,
                            "T" + c,
                            "ن" + c,
                            ColumnType.TEXT,
                            false,
                            null,
                            null,
                            null));
        }
        return columns;
    }
}
