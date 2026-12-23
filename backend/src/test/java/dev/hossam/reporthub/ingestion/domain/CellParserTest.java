package dev.hossam.reporthub.ingestion.domain;

import static org.assertj.core.api.Assertions.assertThat;

import dev.hossam.reporthub.datasets.domain.ColumnType;
import dev.hossam.reporthub.ingestion.domain.CellParser.Result;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Spec F4 D-4: which numbers, dates and texts a cell may hold. */
class CellParserTest {

    private static Result number(RawCell cell) {
        return CellParser.parse(ColumnType.NUMBER, cell);
    }

    private static Object ok(Result result) {
        assertThat(result).isInstanceOf(Result.Ok.class);
        return ((Result.Ok) result).value();
    }

    private static String problem(Result result) {
        assertThat(result).isInstanceOf(Result.Problem.class);
        return ((Result.Problem) result).code();
    }

    @ParameterizedTest
    @CsvSource({
        "23.5, 23.5",
        "' -4 ', -4",
        "+7, 7",
        "0.50, 0.5",
        ".5, 0.5",
        "100, 100",
        "-0, 0",
    })
    void US07_plainNumbersAccepted(String text, String expected) {
        assertThat(ok(number(RawCell.text(text)))).isEqualTo(new BigDecimal(expected));
    }

    @Test
    void US07_arabicIndicDigitsAccepted() {
        assertThat(ok(number(RawCell.text("٢٣٫٥")))).isEqualTo(new BigDecimal("23.5"));
        assertThat(ok(number(RawCell.text("۱۲"))))
                .isEqualTo(new BigDecimal("12")); // Persian digits
        assertThat(ok(number(RawCell.text("−٤")))).isEqualTo(new BigDecimal("-4")); // U+2212 minus
        // bidi marks that Arabic keyboards and copied cells often carry around a number
        assertThat(ok(number(RawCell.text("\u200F23.5\u200E")))).isEqualTo(new BigDecimal("23.5"));
        assertThat(ok(number(RawCell.text("\u00A023.5\u00A0")))).isEqualTo(new BigDecimal("23.5"));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "1,234", "1٬234", "23,5", "1 234", "abc", "1e3", "12-3", "--1", "5.", "١.٢.٣"
            })
    void US07_thousandsSeparatorRejected(String text) {
        assertThat(problem(number(RawCell.text(text)))).isEqualTo("NOT_A_NUMBER");
    }

    @Test
    void US07_xlsxNumberUsesItsShortestDecimal() {
        // Excel stores 23.4 as the double 23.399999999999999 in the sheet XML
        assertThat(ok(number(RawCell.numeric("23.399999999999999"))))
                .isEqualTo(new BigDecimal("23.4"));
        assertThat(ok(number(RawCell.numeric("1.5E-3")))).isEqualTo(new BigDecimal("0.0015"));
        assertThat(ok(number(RawCell.numeric("30")))).isEqualTo(new BigDecimal("30"));
    }

    @Test
    void US07_tooManyDigitsRejected_extraDecimalsRounded() {
        assertThat(problem(number(RawCell.text("1234567890123456")))).isEqualTo("NOT_A_NUMBER");
        assertThat(ok(number(RawCell.text("123456789012345"))))
                .isEqualTo(new BigDecimal("123456789012345"));
        assertThat(ok(number(RawCell.text("0.123456789012345"))))
                .isEqualTo(new BigDecimal("0.123456789"));
        assertThat(ok(number(RawCell.numeric("0.33333333333333331"))))
                .isEqualTo(new BigDecimal("0.3333333333"));
    }

    @Test
    void US07_dateCellInNumberColumnIsNotANumber() {
        assertThat(problem(number(RawCell.date(LocalDate.of(2026, 10, 3)))))
                .isEqualTo("NOT_A_NUMBER");
    }

    @Test
    void US07_isoTextDateAndExcelDateAccepted() {
        LocalDate oct3 = LocalDate.of(2026, 10, 3);
        assertThat(ok(CellParser.parse(ColumnType.DATE, RawCell.date(oct3)))).isEqualTo(oct3);
        assertThat(ok(CellParser.parse(ColumnType.DATE, RawCell.text(" 2026-10-03 "))))
                .isEqualTo(oct3);
        assertThat(ok(CellParser.parse(ColumnType.DATE, RawCell.text("٢٠٢٦-١٠-٠٣"))))
                .isEqualTo(oct3);
        assertThat(ok(CellParser.parse(ColumnType.DATE, RawCell.text("2026-10-03T23:59:59"))))
                .isEqualTo(oct3);
        assertThat(ok(CellParser.parse(ColumnType.DATE, RawCell.text("2026-10-03 08:30"))))
                .isEqualTo(oct3);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "03/10/2026",
                "10/03/2026",
                "2026-02-30",
                "2026-13-01",
                "2026-1-3",
                "2026-10-03T25:00",
                "yesterday"
            })
    void US07_ambiguousOrImpossibleDatesRejected(String text) {
        assertThat(problem(CellParser.parse(ColumnType.DATE, RawCell.text(text))))
                .isEqualTo("NOT_A_DATE");
    }

    @Test
    void US07_plainNumberInDateColumnIsNotADate() {
        // a date typed into a "General" cell is stored as a serial number: no guessing (D-4)
        assertThat(problem(CellParser.parse(ColumnType.DATE, RawCell.numeric("46298"))))
                .isEqualTo("NOT_A_DATE");
    }

    @Test
    void US07_textIsTrimmedAndCleaned() {
        assertThat(ok(CellParser.parse(ColumnType.TEXT, RawCell.text("  Cairo  "))))
                .isEqualTo("Cairo");
        // PostgreSQL jsonb refuses \u0000; other control characters are noise from copy-paste
        assertThat(ok(CellParser.parse(ColumnType.TEXT, RawCell.text("a\u0000b\u0007c"))))
                .isEqualTo("abc");
        assertThat(ok(CellParser.parse(ColumnType.TEXT, RawCell.text("line 1\nline 2"))))
                .isEqualTo("line 1\nline 2");
        // a formula-looking text is just data; it is escaped wherever it is exported (threat model)
        assertThat(ok(CellParser.parse(ColumnType.TEXT, RawCell.text("=1+1")))).isEqualTo("=1+1");
        assertThat(ok(CellParser.parse(ColumnType.TEXT, RawCell.numeric("123")))).isEqualTo("123");
        assertThat(ok(CellParser.parse(ColumnType.TEXT, RawCell.date(LocalDate.of(2026, 10, 3)))))
                .isEqualTo("2026-10-03");
    }

    @Test
    void US07_textOver500Rejected() {
        assertThat(ok(CellParser.parse(ColumnType.TEXT, RawCell.text("x".repeat(500)))))
                .isEqualTo("x".repeat(500));
        assertThat(problem(CellParser.parse(ColumnType.TEXT, RawCell.text("x".repeat(501)))))
                .isEqualTo("TEXT_TOO_LONG");
        // characters, not UTF-16 units: 500 emoji are fine
        assertThat(ok(CellParser.parse(ColumnType.TEXT, RawCell.text("😀".repeat(500)))))
                .isNotNull();
    }

    @Test
    void US07_blankCellsAreEmptyForEveryType() {
        for (ColumnType type : ColumnType.values()) {
            assertThat(CellParser.parse(type, RawCell.text("   ")))
                    .isInstanceOf(Result.Empty.class);
            assertThat(CellParser.parse(type, RawCell.text("\u0000")))
                    .isInstanceOf(Result.Empty.class);
            assertThat(CellParser.parse(type, null)).isInstanceOf(Result.Empty.class);
        }
    }
}
