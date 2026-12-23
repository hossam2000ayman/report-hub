package dev.hossam.reporthub.ingestion.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import dev.hossam.reporthub.datasets.domain.ColumnType;
import dev.hossam.reporthub.datasets.domain.TemplateColumn;
import dev.hossam.reporthub.datasets.domain.TemplateFixtures;
import dev.hossam.reporthub.ingestion.domain.UploadValidator.Format;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Spec F4 §2 and §3 (BR-02, BR-03, BR-10, D-1, D-5, D-7) on one pass over a file. */
class UploadValidatorTest {

    private static final YearMonth OCT = YearMonth.of(2026, 10);

    private static final TemplateColumn NOTE =
            new TemplateColumn(
                    null, "note", "Note", "ملاحظة", ColumnType.TEXT, false, null, null, null);

    private static final List<TemplateColumn> CLIMATE =
            List.of(
                    TemplateFixtures.date(),
                    TemplateFixtures.temperature(),
                    TemplateFixtures.humidity(),
                    NOTE);

    private static final List<String> HEADER_EN =
            List.of("Date", "Temperature (°C)", "Humidity (%)", "Note");

    private static List<RawCell> texts(String... values) {
        return Arrays.stream(values).map(v -> v == null ? null : RawCell.text(v)).toList();
    }

    private static UploadValidator validator() {
        return new UploadValidator(CLIMATE, OCT, Format.XLSX);
    }

    /** Feeds rows numbered from 1, like a file; returns the valid parsed rows. */
    private static List<ParsedRow> feed(UploadValidator validator, List<List<RawCell>> rows) {
        List<ParsedRow> parsed = new ArrayList<>();
        int rowNo = 1;
        for (List<RawCell> row : rows) {
            validator.accept(rowNo++, row).ifPresent(parsed::add);
            if (validator.stopped()) {
                break;
            }
        }
        return parsed;
    }

    private static List<List<RawCell>> file(List<String> header, List<List<RawCell>> data) {
        List<List<RawCell>> rows = new ArrayList<>();
        rows.add(texts(header.toArray(String[]::new)));
        rows.addAll(data);
        return rows;
    }

    @Test
    void US06_validFileGivesTypedRowsByColumnKey() {
        UploadValidator v = validator();
        List<ParsedRow> rows =
                feed(
                        v,
                        file(
                                HEADER_EN,
                                List.of(
                                        List.of(
                                                RawCell.date(LocalDate.of(2026, 10, 1)),
                                                RawCell.numeric("23.399999999999999"),
                                                RawCell.text("55"),
                                                RawCell.text("  ok ")),
                                        texts("2026-10-02", "-30", "100", null))));

        UploadReport report = v.finish();
        assertThat(report.valid()).isTrue();
        assertThat(report.rowCount()).isEqualTo(2);
        assertThat(rows).extracting(ParsedRow::rowNo).containsExactly(2, 3);
        assertThat(rows.get(0).values())
                .containsEntry("reading_date", LocalDate.of(2026, 10, 1))
                .containsEntry("temperature_c", new BigDecimal("23.4"))
                .containsEntry("humidity_pct", new BigDecimal("55"))
                .containsEntry("note", "ok");
        // empty optional cells are left out of the stored row (spec §6)
        assertThat(rows.get(1).values())
                .doesNotContainKey("note")
                .containsEntry("temperature_c", new BigDecimal("-30"));
    }

    @Test
    void BR03_headersMatchInEitherLanguageAnyCaseAnySpacing() {
        UploadValidator v = validator();
        feed(
                v,
                List.of(
                        // mixed per column, in another order, odd case and spacing, a non-breaking
                        // space
                        texts("  humidity   (%) ", "درجة الحرارة (°م)", "NOTE", "date\u00A0"),
                        texts("60", "20", "", "2026-10-05")));
        UploadReport report = v.finish();
        assertThat(report.errors()).isEmpty();
        assertThat(report.rowCount()).isEqualTo(1);
    }

    @Test
    void BR03_missingUnknownDuplicateReportedTogether() {
        UploadValidator v = validator();
        feed(
                v,
                List.of(
                        texts("Date", "Temp", "Humidity (%)", "Notes", "humidity (%)"),
                        texts("2026-10-01", "abc", "", "", "")));
        UploadReport report = v.finish();

        assertThat(report.errors())
                .extracting(
                        UploadProblem::row,
                        UploadProblem::column,
                        UploadProblem::code,
                        UploadProblem::value)
                .containsExactly(
                        tuple(1, "Temperature (°C)", "HEADER_MISSING", null),
                        tuple(1, "Note", "HEADER_MISSING", null),
                        tuple(1, "Temp", "HEADER_UNKNOWN", null),
                        tuple(1, "Notes", "HEADER_UNKNOWN", null),
                        tuple(1, "humidity (%)", "HEADER_DUPLICATE", null));
        // D-5: rows are not checked when the headers are wrong ("abc" isn't reported)
        assertThat(report.rowCount()).isZero();
    }

    @Test
    void BR03_missingColumnsNamedInTheFilesLanguage() {
        UploadValidator v = validator();
        feed(v, List.of(texts("التاريخ", "الرطوبة (%)", "ملاحظة"), texts("2026-10-01", "1", "")));
        assertThat(v.finish().errors())
                .extracting(UploadProblem::column, UploadProblem::code)
                .containsExactly(tuple("درجة الحرارة (°م)", "HEADER_MISSING"));
    }

    @Test
    void BR03_blankHeaderCellsIgnored_butTheirValuesAreReported() {
        UploadValidator v = validator();
        feed(
                v,
                List.of(
                        texts("Date", "Temperature (°C)", "", "Humidity (%)", "Note", ""),
                        texts("2026-10-01", "20", "", "50", "", ""),
                        texts("2026-10-02", "21", "stray", "50", "", "", "x")));
        UploadReport report = v.finish();
        assertThat(report.errors())
                .extracting(
                        UploadProblem::row,
                        UploadProblem::column,
                        UploadProblem::code,
                        UploadProblem::value)
                .containsExactly(
                        tuple(3, "C", "EXTRA_VALUE", "stray"), tuple(3, "G", "EXTRA_VALUE", "x"));
    }

    @Test
    void US07_notANumberMessageHasRowAndColumn() {
        List<List<RawCell>> data = new ArrayList<>();
        for (int day = 1; day <= 20; day++) {
            data.add(texts("2026-10-%02d".formatted(day), day == 14 ? "abc" : "20", "50", ""));
        }
        UploadValidator v = validator();
        List<ParsedRow> parsed = feed(v, file(HEADER_EN, data));
        UploadReport report = v.finish();

        // header = row 1, so the 14th data row is row 15, as in Excel
        assertThat(report.errors())
                .extracting(
                        UploadProblem::row,
                        UploadProblem::column,
                        UploadProblem::code,
                        UploadProblem::message,
                        UploadProblem::value)
                .containsExactly(
                        tuple(15, "Temperature (°C)", "NOT_A_NUMBER", "must be a number", "abc"));
        assertThat(report.valid()).isFalse();
        assertThat(parsed)
                .hasSize(19); // the caller must not store anything when the report is invalid
    }

    @Test
    void US07_requiredEmptyRejected_optionalEmptyAllowed() {
        UploadValidator v = validator();
        feed(
                v,
                file(
                        HEADER_EN,
                        List.of(
                                texts("2026-10-01", "", "50", ""),
                                texts("2026-10-02", "20", "50"))));
        // the second row is shorter than the header: its missing cells are empty
        assertThat(v.finish().errors())
                .extracting(
                        UploadProblem::row,
                        UploadProblem::column,
                        UploadProblem::code,
                        UploadProblem::value)
                .containsExactly(tuple(2, "Temperature (°C)", "REQUIRED", null));
    }

    @Test
    void US07_belowMinAboveMax() {
        UploadValidator v = validator();
        feed(
                v,
                file(
                        HEADER_EN,
                        List.of(
                                texts("2026-10-01", "-30", "100", ""), // bounds are inclusive
                                texts("2026-10-02", "-30.01", "0", ""),
                                texts("2026-10-03", "70.5", "100.1", ""))));
        assertThat(v.finish().errors())
                .extracting(UploadProblem::row, UploadProblem::code, UploadProblem::message)
                .containsExactly(
                        tuple(3, "BELOW_MIN", "must be at least -30"),
                        tuple(4, "ABOVE_MAX", "must be at most 70"),
                        tuple(4, "ABOVE_MAX", "must be at most 100"));
    }

    @Test
    void BR10_dateOutsideMonthRejected() {
        UploadValidator v = validator();
        feed(
                v,
                file(
                        HEADER_EN,
                        List.of(
                                texts("2026-10-31", "20", "50", ""),
                                texts("2026-11-01", "20", "50", ""),
                                texts("2025-10-15", "20", "50", ""))));
        assertThat(v.finish().errors())
                .extracting(
                        UploadProblem::row,
                        UploadProblem::code,
                        UploadProblem::message,
                        UploadProblem::value)
                .containsExactly(
                        tuple(3, "DATE_OUTSIDE_MONTH", "date must be inside 2026-10", "2026-11-01"),
                        tuple(
                                4,
                                "DATE_OUTSIDE_MONTH",
                                "date must be inside 2026-10",
                                "2025-10-15"));
    }

    @Test
    void US07_textOver500Rejected_valueShownShortened() {
        UploadValidator v = validator();
        feed(v, file(HEADER_EN, List.of(texts("2026-10-01", "20", "50", "y".repeat(501)))));
        UploadProblem problem = v.finish().errors().getFirst();
        assertThat(problem.code()).isEqualTo("TEXT_TOO_LONG");
        assertThat(problem.value()).hasSize(50); // the bad value is a hint, not a copy of the cell
    }

    @Test
    void BR02_emptyRowsSkippedKeepingRowNumbers() {
        UploadValidator v = validator();
        List<ParsedRow> rows =
                feed(
                        v,
                        List.of(
                                texts(
                                        "",
                                        ""), // leading empty row: the header is the first non-empty
                                // row
                                texts(HEADER_EN.toArray(String[]::new)),
                                texts("2026-10-01", "20", "50", ""),
                                List.of(), // an empty spacer row (D-7)
                                texts(" ", "", "\u00A0", null),
                                texts("2026-10-02", "x", "50", "")));
        UploadReport report = v.finish();
        assertThat(rows).extracting(ParsedRow::rowNo).containsExactly(3);
        assertThat(report.errors()).extracting(UploadProblem::row).containsExactly(6);
    }

    @Test
    void BR02_headerOnlyIsNoRows_emptyFileIsMissingEveryHeader() {
        UploadValidator headerOnly = validator();
        feed(headerOnly, file(HEADER_EN, List.of()));
        assertThat(headerOnly.finish().errors())
                .extracting(UploadProblem::row, UploadProblem::code)
                .containsExactly(tuple(null, "NO_ROWS"));

        UploadValidator empty = validator();
        feed(empty, List.of(texts("", "")));
        assertThat(empty.finish().errors())
                .extracting(UploadProblem::row, UploadProblem::column, UploadProblem::code)
                .containsExactly(
                        tuple(1, "Date", "HEADER_MISSING"),
                        tuple(1, "Temperature (°C)", "HEADER_MISSING"),
                        tuple(1, "Humidity (%)", "HEADER_MISSING"),
                        tuple(1, "Note", "HEADER_MISSING"));
    }

    @Test
    void BR02_stopsAt50001Rows() {
        UploadValidator v = validator();
        v.accept(1, texts(HEADER_EN.toArray(String[]::new)));
        List<RawCell> bad = texts("2026-10-01", "abc", "50", "");
        int rowNo = 2;
        while (!v.stopped()) {
            v.accept(rowNo++, bad);
        }
        UploadReport report = v.finish();
        // exactly one error: the file must be split anyway, so row errors would only be noise
        assertThat(report.errors())
                .extracting(UploadProblem::row, UploadProblem::code)
                .containsExactly(tuple(50_002, "TOO_MANY_ROWS"));
        assertThat(report.totalErrors()).isEqualTo(1);
        assertThat(rowNo).isEqualTo(50_003);
    }

    @Test
    void BR02_fiftyThousandRowsAreFine() {
        UploadValidator v = validator();
        v.accept(1, texts(HEADER_EN.toArray(String[]::new)));
        List<RawCell> good = texts("2026-10-01", "20", "50", "");
        for (int rowNo = 2; rowNo <= 50_001; rowNo++) {
            v.accept(rowNo, good);
        }
        assertThat(v.stopped()).isFalse();
        assertThat(v.finish().rowCount()).isEqualTo(50_000);
    }

    @Test
    void BR02_errorsCappedAt1000WithTotal() {
        UploadValidator v = validator();
        v.accept(1, texts(HEADER_EN.toArray(String[]::new)));
        for (int rowNo = 2; rowNo <= 1_501; rowNo++) {
            v.accept(rowNo, texts("2026-11-01", "abc", "50", "")); // two errors per row
        }
        UploadReport report = v.finish();
        assertThat(report.errors()).hasSize(1_000);
        assertThat(report.totalErrors()).isEqualTo(3_000);
        assertThat(report.truncated()).isTrue();
        assertThat(report.errors().getLast().row()).isEqualTo(501);
    }

    @Test
    void BR02_semicolonCsvGivesWrongDelimiter() {
        UploadValidator csv = new UploadValidator(CLIMATE, OCT, Format.CSV);
        feed(
                csv,
                List.of(
                        texts("Date;Temperature (°C);Humidity (%);Note"),
                        texts("2026-10-01;20;50;")));
        assertThat(csv.finish().errors())
                .extracting(UploadProblem::row, UploadProblem::code)
                .containsExactly(tuple(1, "WRONG_DELIMITER"));
    }

    @Test
    void US06_parsedRowValuesCannotBeChanged() {
        UploadValidator v = validator();
        List<ParsedRow> rows =
                feed(v, file(HEADER_EN, List.of(texts("2026-10-01", "20", "50", ""))));
        Optional<ParsedRow> first = rows.stream().findFirst();
        assertThat(first).isPresent();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> first.get().values().put("x", 1))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
