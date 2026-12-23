package dev.hossam.reporthub.ingestion.infra;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.hossam.reporthub.ingestion.TestSpreadsheets;
import dev.hossam.reporthub.ingestion.TestSpreadsheets.Formula;
import dev.hossam.reporthub.ingestion.domain.RawCell;
import dev.hossam.reporthub.ingestion.domain.UnreadableFileException;
import dev.hossam.reporthub.ingestion.domain.UnreadableFileException.Reason;
import dev.hossam.reporthub.ingestion.domain.UploadValidator.Format;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Spec F4 §2 / §3 (BR-02): file type detection and the streaming readers, on generated fixtures.
 */
class SpreadsheetReaderTest {

    @TempDir Path dir;

    private final PoiSpreadsheetReader reader = new PoiSpreadsheetReader();

    private Path file(String name, byte[] bytes) throws IOException {
        return Files.write(dir.resolve(name), bytes);
    }

    /** Reads every row; returns rows by row number. */
    private Map<Integer, List<RawCell>> readAll(Path file, String name)
            throws UnreadableFileException {
        Format format = reader.detect(file, name);
        Map<Integer, List<RawCell>> rows = new LinkedHashMap<>();
        reader.read(
                file,
                format,
                (rowNo, cells) -> {
                    rows.put(rowNo, cells);
                    return true;
                });
        return rows;
    }

    private Reason refusal(String name, byte[] bytes) throws IOException {
        Path file = file(name, bytes);
        try {
            readAll(file, name);
        } catch (UnreadableFileException e) {
            return e.reason();
        }
        throw new AssertionError("expected " + name + " to be refused");
    }

    private static List<String> displays(List<RawCell> cells) {
        List<String> out = new ArrayList<>();
        for (RawCell cell : cells) {
            out.add(cell == null ? null : cell.display());
        }
        return out;
    }

    @Test
    void BR02_xlsxCellsKeepTheirKind() throws Exception {
        byte[] xlsx =
                TestSpreadsheets.xlsx(
                        List.of(
                                List.of("Date", "Temperature (°C)", "Note"),
                                Arrays.asList(LocalDate.of(2026, 10, 3), 23.4, "ok")));
        Map<Integer, List<RawCell>> rows = readAll(file("c.xlsx", xlsx), "c.xlsx");

        assertThat(rows.get(1))
                .containsExactly(
                        RawCell.text("Date"),
                        RawCell.text("Temperature (°C)"),
                        RawCell.text("Note"));
        List<RawCell> data = rows.get(2);
        assertThat(data.get(0)).isEqualTo(RawCell.date(LocalDate.of(2026, 10, 3)));
        assertThat(data.get(1)).isInstanceOf(RawCell.Numeric.class);
        assertThat(data.get(1).display()).isEqualTo("23.4");
        assertThat(data.get(2)).isEqualTo(RawCell.text("ok"));
    }

    @Test
    void BR02_xlsxFirstSheetOnly() throws Exception {
        List<List<Object>> data = List.of(List.of("Date"), List.of("data"));
        List<List<Object>> junk = List.of(List.of("Junk"), List.of("junk"));

        assertThat(
                        displays(
                                readAll(
                                                file(
                                                        "a.xlsx",
                                                        TestSpreadsheets.xlsxTwoSheets(
                                                                data, junk, false)),
                                                "a.xlsx")
                                        .get(1)))
                .containsExactly("Date");
        // "first" means first in the workbook's order, as the user sees the tabs
        assertThat(
                        displays(
                                readAll(
                                                file(
                                                        "b.xlsx",
                                                        TestSpreadsheets.xlsxTwoSheets(
                                                                data, junk, true)),
                                                "b.xlsx")
                                        .get(1)))
                .containsExactly("Junk");
    }

    @Test
    void BR02_xlsxFormulaUsesCachedValue() throws Exception {
        byte[] xlsx =
                TestSpreadsheets.xlsx(
                        List.of(
                                List.of("A", "B", "C"),
                                List.of(
                                        new Formula("20+3.5", true),
                                        new Formula("1+1", false),
                                        new Formula("\"x\"&\"y\"", true))));
        List<RawCell> row = readAll(file("f.xlsx", xlsx), "f.xlsx").get(2);
        assertThat(row.get(0).display()).isEqualTo("23.5");
        assertThat(row.get(1)).isNull(); // never calculated: treated as empty (spec §2)
        assertThat(row.get(2)).isEqualTo(RawCell.text("xy"));
    }

    @Test
    void BR02_emptyRowsSkippedKeepingRowNumbers() throws Exception {
        List<List<Object>> rows = new ArrayList<>();
        rows.add(List.of("Date"));
        rows.add(null); // row 2 doesn't exist in the file
        rows.add(Arrays.asList(null, null, "C4")); // row 3: a cell in column C only
        byte[] xlsx = TestSpreadsheets.xlsx(rows);
        Map<Integer, List<RawCell>> read = readAll(file("e.xlsx", xlsx), "e.xlsx");
        assertThat(read.keySet()).containsExactly(1, 3);
        assertThat(displays(read.get(3))).containsExactly(null, null, "C4");
    }

    @Test
    void BR02_xlsx1904DatesReadCorrectly() throws Exception {
        LocalDate oct3 = LocalDate.of(2026, 10, 3);
        byte[] xlsx = TestSpreadsheets.xlsx1904(List.of(List.of("Date"), List.of(oct3)));
        assertThat(readAll(file("m.xlsx", xlsx), "m.xlsx").get(2).getFirst())
                .isEqualTo(RawCell.date(oct3));
    }

    @Test
    void BR02_csvWithAndWithoutBom() throws Exception {
        String text =
                "التاريخ,درجة الحرارة (°م)\r\n2026-10-01,\"23.5\"\r\n\"a, b\",\"line 1\nline 2\"\r\n";
        for (boolean bom : new boolean[] {false, true}) {
            Map<Integer, List<RawCell>> rows =
                    readAll(
                            file("s.csv", TestSpreadsheets.csv(text, bom, StandardCharsets.UTF_8)),
                            "s.csv");
            assertThat(displays(rows.get(1)))
                    .containsExactly("التاريخ", "درجة الحرارة (°م)"); // no BOM in the header
            assertThat(displays(rows.get(2))).containsExactly("2026-10-01", "23.5");
            // quoted commas and line breaks stay inside one cell; the record is still row 3
            assertThat(displays(rows.get(3))).containsExactly("a, b", "line 1\nline 2");
        }
    }

    @Test
    void BR02_csvEmptyLinesKeepRowNumbers() throws Exception {
        Map<Integer, List<RawCell>> rows =
                readAll(file("e.csv", TestSpreadsheets.csv("A,B\n\n1,2\n")), "e.csv");
        assertThat(rows.keySet()).containsExactly(1, 2, 3);
        assertThat(displays(rows.get(3))).containsExactly("1", "2");
    }

    @Test
    void BR02_csvWindows1256IsBadEncoding() throws Exception {
        byte[] ansi =
                TestSpreadsheets.csv(
                        "التاريخ,القيمة\n2026-10-01,5\n", false, Charset.forName("windows-1256"));
        assertThat(refusal("ansi.csv", ansi)).isEqualTo(Reason.BAD_ENCODING);
    }

    @Test
    void BR02_badBytesNearTheEndAreStillFound() throws Exception {
        String good = "A\n" + "1\n".repeat(100_000);
        byte[] bytes = TestSpreadsheets.csv(good);
        byte[] withBad = Arrays.copyOf(bytes, bytes.length + 2);
        withBad[bytes.length] = (byte) 0xC7; // a lone Windows-1256 letter
        withBad[bytes.length + 1] = '\n';
        assertThat(refusal("late.csv", withBad)).isEqualTo(Reason.BAD_ENCODING);
    }

    @Test
    void BR02_csvWithAnUnclosedQuoteIsDamaged() throws Exception {
        assertThat(refusal("q.csv", TestSpreadsheets.csv("A,B\n\"open,2\n")))
                .isEqualTo(Reason.DAMAGED);
    }

    @Test
    void BR02_xlsIsUnsupported() throws Exception {
        assertThat(refusal("old.xls", TestSpreadsheets.xls())).isEqualTo(Reason.OLD_OR_ENCRYPTED);
        assertThat(refusal("old.xlsx", TestSpreadsheets.xls())).isEqualTo(Reason.OLD_OR_ENCRYPTED);
    }

    @Test
    void BR02_encryptedXlsxIsUnsupported() throws Exception {
        byte[] plain = TestSpreadsheets.xlsx(List.of(List.of("Date")));
        assertThat(refusal("locked.xlsx", TestSpreadsheets.encryptedXlsx(plain)))
                .isEqualTo(Reason.OLD_OR_ENCRYPTED);
    }

    @Test
    void BR02_strictOoxmlIsUnsupported() throws Exception {
        byte[] plain = TestSpreadsheets.xlsx(List.of(List.of("Date")));
        assertThat(refusal("strict.xlsx", TestSpreadsheets.strictXlsx(plain)))
                .isEqualTo(Reason.STRICT_OOXML);
    }

    @Test
    void BR02_pdfRenamedToXlsxIsUnsupported() throws Exception {
        assertThat(refusal("fake.xlsx", TestSpreadsheets.pdf())).isEqualTo(Reason.WRONG_TYPE);
        assertThat(refusal("fake.csv", TestSpreadsheets.pdf())).isEqualTo(Reason.WRONG_TYPE);
    }

    @Test
    void BR02_extensionAndContentMustAgree() throws Exception {
        byte[] xlsx = TestSpreadsheets.xlsx(List.of(List.of("Date")));
        assertThat(refusal("real-excel.csv", xlsx)).isEqualTo(Reason.WRONG_TYPE);
        assertThat(refusal("data.txt", TestSpreadsheets.csv("A\n1\n")))
                .isEqualTo(Reason.WRONG_TYPE);
        assertThat(refusal("noextension", TestSpreadsheets.csv("A\n1\n")))
                .isEqualTo(Reason.WRONG_TYPE);
        assertThat(refusal("damaged.xlsx", Arrays.copyOf(xlsx, 40))).isEqualTo(Reason.DAMAGED);
        // upper-case extensions are fine
        assertThat(readAll(file("UP.XLSX", xlsx), "UP.XLSX")).containsKey(1);
    }

    @Test
    void BR02_zipBombRefused() throws Exception {
        byte[] plain = TestSpreadsheets.xlsx(List.of(List.of("Date")));
        assertThat(refusal("bomb.xlsx", TestSpreadsheets.zipBombXlsx(plain)))
                .isEqualTo(Reason.TOO_MUCH_DATA);
    }

    /**
     * Threat model (security review, H1): parts POI parses whole are capped before it opens them.
     */
    @Test
    void BR02_oversizedContentTypesPartRefused() throws Exception {
        byte[] plain = TestSpreadsheets.xlsx(List.of(List.of("Date"), List.of("2026-10-01")));
        byte[] big =
                TestSpreadsheets.rewriteZip(
                        plain,
                        "[Content_Types].xml",
                        text ->
                                text.replace(
                                        "<Types",
                                        TestSpreadsheets.randomComment(2_000_000) + "<Types"));

        assertThat(refusal("big.xlsx", big)).isEqualTo(Reason.TOO_MUCH_DATA);
    }

    @Test
    void BR02_oversizedRelationshipsPartRefused() throws Exception {
        byte[] plain = TestSpreadsheets.xlsx(List.of(List.of("Date"), List.of("2026-10-01")));
        byte[] big =
                TestSpreadsheets.rewriteZip(
                        plain,
                        "_rels/.rels",
                        text ->
                                text.replace(
                                        "<Relationships",
                                        TestSpreadsheets.randomComment(2_000_000)
                                                + "<Relationships"));

        assertThat(refusal("big.xlsx", big)).isEqualTo(Reason.TOO_MUCH_DATA);
    }

    @Test
    void BR02_tooManyZipEntriesRefused() throws Exception {
        byte[] plain = TestSpreadsheets.xlsx(List.of(List.of("Date"), List.of("2026-10-01")));

        assertThat(refusal("many.xlsx", TestSpreadsheets.withExtraEntries(plain, 2_000)))
                .isEqualTo(Reason.TOO_MUCH_DATA);
        // a normal workbook with a few extra parts is still fine
        Path ok = file("ok.xlsx", TestSpreadsheets.withExtraEntries(plain, 20));
        assertThat(readAll(ok, "ok.xlsx")).hasSize(2);
    }

    /** A big part under any name is capped: the rule isn't "known names only" (review H1). */
    @Test
    void BR02_bigPartUnderAnUnusualNameRefused() throws Exception {
        byte[] plain = TestSpreadsheets.xlsx(List.of(List.of("Date"), List.of("2026-10-01")));
        byte[] big =
                TestSpreadsheets.withEntries(
                        plain,
                        1,
                        i -> "xl/props-renamed.xml",
                        i -> "<p>" + TestSpreadsheets.randomComment(2_000_000) + "</p>",
                        null);

        assertThat(refusal("renamed.xlsx", big)).isEqualTo(Reason.TOO_MUCH_DATA);
    }

    /** Many parts each just under the per-part cap hit the total budget. */
    @Test
    void BR02_manyPartsJustUnderTheCapHitTheTotal() throws Exception {
        byte[] plain = TestSpreadsheets.xlsx(List.of(List.of("Date"), List.of("2026-10-01")));
        String almostOneMb = TestSpreadsheets.randomComment(900_000);
        byte[] many =
                TestSpreadsheets.withEntries(
                        plain, 6, i -> "xl/_rels/extra" + i + ".xml.rels", i -> almostOneMb, null);

        assertThat(refusal("many-rels.xlsx", many)).isEqualTo(Reason.TOO_MUCH_DATA);
    }

    /** A declared content type can't lift the cap off a part POI parses whole (review H1). */
    @Test
    void BR02_bigRelsDeclaredAsAnImageRefused() throws Exception {
        byte[] plain = TestSpreadsheets.xlsx(List.of(List.of("Date"), List.of("2026-10-01")));
        byte[] declared =
                TestSpreadsheets.rewriteZip(
                        plain,
                        "[Content_Types].xml",
                        t ->
                                t.replace(
                                        "</Types>",
                                        "<Override PartName=\"/xl/_rels/workbook.xml.rels\" ContentType=\"image/png\"/></Types>"));
        byte[] big =
                TestSpreadsheets.rewriteZip(
                        declared,
                        "xl/_rels/workbook.xml.rels",
                        t ->
                                t.replace(
                                        "<Relationships",
                                        TestSpreadsheets.randomComment(2_000_000)
                                                + "<Relationships"));

        assertThat(refusal("rels.xlsx", big)).isIn(Reason.TOO_MUCH_DATA, Reason.DAMAGED);
    }

    /** The workbook part is found through the root relationships and always capped. */
    @Test
    void BR02_bigWorkbookDeclaredAsASheetRefused() throws Exception {
        byte[] plain = TestSpreadsheets.xlsx(List.of(List.of("Date"), List.of("2026-10-01")));
        byte[] declared =
                TestSpreadsheets.rewriteZip(
                        plain,
                        "[Content_Types].xml",
                        t ->
                                t.replace(
                                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml",
                                        "application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"));
        byte[] big =
                TestSpreadsheets.rewriteZip(
                        declared,
                        "xl/workbook.xml",
                        t ->
                                t.replace(
                                        "<workbook",
                                        TestSpreadsheets.randomComment(2_000_000) + "<workbook"));

        assertThat(refusal("wb.xlsx", big)).isIn(Reason.TOO_MUCH_DATA, Reason.WRONG_TYPE);
    }

    /** Root relationships POI would resolve differently from a plain path are refused. */
    @Test
    void BR02_unusualRootTargetsRefused() throws Exception {
        byte[] plain = TestSpreadsheets.xlsx(List.of(List.of("Date"), List.of("2026-10-01")));

        byte[] dotted =
                TestSpreadsheets.rewriteZip(
                        plain,
                        "_rels/.rels",
                        t ->
                                t.replace(
                                        "Target=\"xl/workbook.xml\"",
                                        "Target=\"./xl/workbook.xml\""));
        assertThat(refusal("dotted.xlsx", dotted)).isIn(Reason.DAMAGED, Reason.WRONG_TYPE);

        byte[] external =
                TestSpreadsheets.rewriteZip(
                        plain,
                        "_rels/.rels",
                        t ->
                                t.replace(
                                        "Target=\"xl/workbook.xml\"",
                                        "Target=\"xl/workbook.xml\" TargetMode=\"External\""));
        assertThat(refusal("external.xlsx", external)).isIn(Reason.DAMAGED, Reason.WRONG_TYPE);
    }

    /** Names that could be spelled two ways (percent escapes, non-ASCII) are refused. */
    @Test
    void BR02_encodedOrNonAsciiNamesRefused() throws Exception {
        byte[] plain = TestSpreadsheets.xlsx(List.of(List.of("Date"), List.of("2026-10-01")));
        byte[] nonAscii =
                TestSpreadsheets.withEntries(plain, 1, i -> "xl/\u00e9.xml", i -> "<a/>", null);
        assertThat(refusal("nonascii.xlsx", nonAscii)).isEqualTo(Reason.DAMAGED);

        byte[] escaped =
                TestSpreadsheets.rewriteZip(
                        plain,
                        "[Content_Types].xml",
                        t ->
                                t.replace(
                                        "</Types>",
                                        "<Override PartName=\"/xl/%C3%A9.xml\" ContentType=\"image/png\"/></Types>"));
        assertThat(refusal("escaped.xlsx", escaped)).isEqualTo(Reason.DAMAGED);
    }

    /** A content-types entry in a foreign namespace can't mask a part (namespace confusion). */
    @Test
    void BR02_foreignNamespaceInContentTypesRefused() throws Exception {
        byte[] plain = TestSpreadsheets.xlsx(List.of(List.of("Date"), List.of("2026-10-01")));
        byte[] masked =
                TestSpreadsheets.rewriteZip(
                        plain,
                        "[Content_Types].xml",
                        t ->
                                t.replace(
                                        "</Types>",
                                        "<x:Override xmlns:x=\"urn:other\" PartName=\"/docProps/core.xml\" ContentType=\"image/png\"/></Types>"));

        assertThat(refusal("masked.xlsx", masked)).isEqualTo(Reason.DAMAGED);
    }

    /** Names that two zip readers could see differently are refused outright. */
    @Test
    void BR02_ambiguousPartNamesRefused() throws Exception {
        byte[] plain = TestSpreadsheets.xlsx(List.of(List.of("Date"), List.of("2026-10-01")));

        for (String bad : List.of("xl\\worksheets\\sheet9.xml", "/xl/x.xml", "xl/../x.xml")) {
            byte[] file = TestSpreadsheets.withEntries(plain, 1, i -> bad, i -> "<a/>", null);
            assertThat(refusal("bad.xlsx", file)).as(bad).isEqualTo(Reason.DAMAGED);
        }
        byte[] twice =
                TestSpreadsheets.withEntries(plain, 1, i -> "XL/WORKBOOK.XML", i -> "<a/>", null);
        assertThat(refusal("twice.xlsx", twice)).isEqualTo(Reason.DAMAGED);
    }

    /**
     * Bytes that look like a second end-of-central-directory record in the archive comment: POI
     * only ever opens a clean copy of the entries we checked, so it reads the same workbook.
     */
    @Test
    void BR02_fakeEndRecordInTheCommentChangesNothing() throws Exception {
        byte[] plain = TestSpreadsheets.xlsx(List.of(List.of("Date"), List.of("2026-10-01")));
        byte[] tricky =
                TestSpreadsheets.withEntries(
                        plain, 0, i -> "", i -> "", "PK\u0005\u0006\u0000\u0000\u0000\u0000");

        assertThat(readAll(file("tricky.xlsx", tricky), "tricky.xlsx")).hasSize(2);
    }

    @Test
    void BR02_tooManySharedTextsRefused() throws Exception {
        List<List<Object>> rows = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            rows.add(List.of("text " + i));
        }
        Path file = file("t.xlsx", TestSpreadsheets.xlsx(rows));
        XlsxRowReader small = new XlsxRowReader(10, 1_000_000);
        assertThatThrownBy(() -> small.read(file, (n, c) -> true))
                .isInstanceOf(UnreadableFileException.class)
                .extracting(e -> ((UnreadableFileException) e).reason())
                .isEqualTo(Reason.TOO_MUCH_DATA);
    }

    @Test
    void BR02_readersStopWhenAsked() throws Exception {
        List<List<Object>> rows = new ArrayList<>();
        StringBuilder csv = new StringBuilder();
        for (int i = 1; i <= 100; i++) {
            rows.add(List.of("r" + i));
            csv.append("r").append(i).append('\n');
        }
        for (var entry :
                Map.of(
                                "s.xlsx",
                                TestSpreadsheets.xlsx(rows),
                                "s.csv",
                                TestSpreadsheets.csv(csv.toString()))
                        .entrySet()) {
            Path file = file(entry.getKey(), entry.getValue());
            List<Integer> seen = new ArrayList<>();
            reader.read(
                    file,
                    reader.detect(file, entry.getKey()),
                    (rowNo, cells) -> {
                        seen.add(rowNo);
                        return rowNo < 5;
                    });
            assertThat(seen).as(entry.getKey()).containsExactly(1, 2, 3, 4, 5);
        }
    }

    @Test
    void BR02_csvTooManyColumnsRefusedBeforeTheRecordIsBuilt() throws Exception {
        String ok = "A" + ",".repeat(1_023) + "\n";
        assertThat(readAll(file("w.csv", TestSpreadsheets.csv(ok)), "w.csv").get(1)).hasSize(1_024);
        String wide = "A" + ",".repeat(1_024) + "\n";
        assertThat(refusal("wide.csv", TestSpreadsheets.csv(wide)))
                .isEqualTo(Reason.TOO_MANY_COLUMNS);
        // commas inside quotes are text, not columns
        String quoted = "\"" + ",".repeat(5_000) + "\"\n";
        assertThat(readAll(file("q.csv", TestSpreadsheets.csv(quoted)), "q.csv").get(1)).hasSize(1);
        // a quote in the middle of a field is plain text (Commons CSV's rule), so these commas
        // count
        String midQuote = "a\"b" + ",".repeat(1_024) + "\n";
        assertThat(refusal("mid.csv", TestSpreadsheets.csv(midQuote)))
                .isEqualTo(Reason.TOO_MANY_COLUMNS);
        // escaped quotes keep the field open; CR-only line ends count as records
        String escaped = "\"say \"\"hi\"\", ok\",2\r3,4\r\n";
        Map<Integer, List<RawCell>> rows =
                readAll(file("esc.csv", TestSpreadsheets.csv(escaped)), "esc.csv");
        assertThat(displays(rows.get(1))).containsExactly("say \"hi\", ok", "2");
        assertThat(displays(rows.get(2))).containsExactly("3", "4");
    }

    @Test
    void BR02_csvCellLongerThanExcelAllowsRefused() throws Exception {
        assertThat(refusal("long.csv", TestSpreadsheets.csv("A\n" + "x".repeat(40_000) + "\n")))
                .isEqualTo(Reason.TOO_MUCH_DATA);
    }

    @Test
    void BR02_styledEmptyCellsFarRightCostNothing() throws Exception {
        byte[] plain = TestSpreadsheets.xlsx(List.of(List.of("Date")));
        StringBuilder rows = new StringBuilder();
        for (int r = 1; r <= 2_000; r++) {
            rows.append("<row r=\"")
                    .append(r)
                    .append("\"><c r=\"A")
                    .append(r)
                    .append("\" t=\"inlineStr\"><is><t>v</t></is></c><c r=\"XFD")
                    .append(r)
                    .append("\" s=\"0\"/></row>");
        }
        Map<Integer, List<RawCell>> read =
                readAll(
                        file("styled.xlsx", TestSpreadsheets.withSheetData(plain, rows.toString())),
                        "styled.xlsx");
        assertThat(read).hasSize(2_000);
        assertThat(read.get(2_000)).hasSize(1); // not padded to 16,384 positions
    }

    @Test
    void BR02_valueBeyondColumn1024Refused() throws Exception {
        byte[] plain = TestSpreadsheets.xlsx(List.of(List.of("Date")));
        // AMJ is position 1,023 (the last allowed), AMK is 1,024
        String last = "<row r=\"1\"><c r=\"AMJ1\" t=\"inlineStr\"><is><t>v</t></is></c></row>";
        assertThat(
                        readAll(
                                        file(
                                                "amj.xlsx",
                                                TestSpreadsheets.withSheetData(plain, last)),
                                        "amj.xlsx")
                                .get(1))
                .hasSize(1_024);
        String beyond = "<row r=\"1\"><c r=\"AMK1\"><v>1</v></c></row>";
        assertThat(refusal("amk.xlsx", TestSpreadsheets.withSheetData(plain, beyond)))
                .isEqualTo(Reason.TOO_MANY_COLUMNS);
    }

    @Test
    void BR02_hugeXmlTagRefused() throws Exception {
        byte[] plain = TestSpreadsheets.xlsx(List.of(List.of("Date")));
        String hugeAttribute =
                "<row r=\"1\"><c r=\"A1\" x=\"" + "a".repeat(70_000) + "\"><v>1</v></c></row>";
        assertThat(refusal("tag.xlsx", TestSpreadsheets.withSheetData(plain, hugeAttribute)))
                .isEqualTo(Reason.TOO_MUCH_DATA);
    }

    @Test
    void BR02_commentsCdataAndLongInstructionsRefused() throws Exception {
        byte[] plain = TestSpreadsheets.xlsx(List.of(List.of("Date")));
        String row = "<row r=\"1\"><c r=\"A1\" t=\"inlineStr\"><is><t>v</t></is></c></row>";
        // a comment with an early ">" used to end the count while the parser buffered the rest
        String comment = "<!-- a > b " + "x".repeat(70_000) + " -->" + row;
        assertThat(refusal("comment.xlsx", TestSpreadsheets.withSheetData(plain, comment)))
                .isEqualTo(Reason.DAMAGED);
        assertThat(
                        refusal(
                                "short-comment.xlsx",
                                TestSpreadsheets.withSheetData(plain, "<!-- ' -->" + row)))
                .isEqualTo(Reason.DAMAGED);
        String cdata =
                "<row r=\"1\"><c r=\"A1\" t=\"inlineStr\"><is><t><![CDATA[v]]></t></is></c></row>";
        assertThat(refusal("cdata.xlsx", TestSpreadsheets.withSheetData(plain, cdata)))
                .isEqualTo(Reason.DAMAGED);
        // processing instructions after the declaration: Excel writes none
        assertThat(refusal("pi.xlsx", TestSpreadsheets.withSheetData(plain, "<?note a?>" + row)))
                .isEqualTo(Reason.DAMAGED);
        // "?>" inside a quoted declaration value doesn't end the declaration; it is capped anyway
        String sneaky =
                "<?xml version=\"1.0\" encoding=\"?>" + "x".repeat(70_000) + "\"?><worksheet/>";
        assertThat(
                        refusal(
                                "decl.xlsx",
                                TestSpreadsheets.withSheetBytes(
                                        plain, sneaky.getBytes(StandardCharsets.UTF_8))))
                .isEqualTo(Reason.DAMAGED);
        // a first instruction that isn't the declaration: the parser would end it at the first "?>"
        String other = "<?a '?><!--'?>" + "x".repeat(70_000) + "--><worksheet/>";
        assertThat(
                        refusal(
                                "other.xlsx",
                                TestSpreadsheets.withSheetBytes(
                                        plain, other.getBytes(StandardCharsets.UTF_8))))
                .isEqualTo(Reason.DAMAGED);
        // the declaration must come first, with nothing before it
        String late = " <?xml version=\"1.0\"?><worksheet/>";
        assertThat(
                        refusal(
                                "late.xlsx",
                                TestSpreadsheets.withSheetBytes(
                                        plain, late.getBytes(StandardCharsets.UTF_8))))
                .isEqualTo(Reason.DAMAGED);
        // every normal part starts with a declaration: still fine
        assertThat(readAll(file("ok.xlsx", TestSpreadsheets.withSheetData(plain, row)), "ok.xlsx"))
                .containsKey(1);
    }

    @Test
    void BR02_xmlPartsMustBeUtf8() throws Exception {
        byte[] plain = TestSpreadsheets.xlsx(List.of(List.of("Date")));
        String sheet =
                "<?xml version=\"1.0\" encoding=\"UTF-16\"?><worksheet"
                        + " xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>"
                        + "<row r=\"1\"><c r=\"A1\" t=\"inlineStr\"><is><t>Date</t></is></c></row></sheetData></worksheet>";
        // a UTF-16 part (with its byte order mark) is refused, never parsed in a second encoding
        byte[] utf16 = sheet.getBytes(StandardCharsets.UTF_16);
        assertThat(refusal("utf16.xlsx", TestSpreadsheets.withSheetBytes(plain, utf16)))
                .isEqualTo(Reason.DAMAGED);
        byte[] utf16le =
                sheet.getBytes(StandardCharsets.UTF_16LE); // no BOM: NUL characters, not XML
        assertThat(refusal("utf16le.xlsx", TestSpreadsheets.withSheetBytes(plain, utf16le)))
                .isEqualTo(Reason.DAMAGED);
        // a UTF-8 part with a byte order mark still reads
        byte[] utf8 = sheet.replace("UTF-16", "UTF-8").getBytes(StandardCharsets.UTF_8);
        byte[] withBom = new byte[utf8.length + 3];
        withBom[0] = (byte) 0xEF;
        withBom[1] = (byte) 0xBB;
        withBom[2] = (byte) 0xBF;
        System.arraycopy(utf8, 0, withBom, 3, utf8.length);
        assertThat(
                        displays(
                                readAll(
                                                file(
                                                        "bom.xlsx",
                                                        TestSpreadsheets.withSheetBytes(
                                                                plain, withBom)),
                                                "bom.xlsx")
                                        .get(1)))
                .containsExactly("Date");
    }

    @Test
    void BR02_rowNumbersMustIncrease() throws Exception {
        byte[] plain = TestSpreadsheets.xlsx(List.of(List.of("Date")));
        String cell = "<c t=\"inlineStr\"><is><t>v</t></is></c>";
        String repeated = "<row r=\"2\">" + cell + "</row><row r=\"2\">" + cell + "</row>";
        assertThat(refusal("dup.xlsx", TestSpreadsheets.withSheetData(plain, repeated)))
                .isEqualTo(Reason.DAMAGED);
        String backwards = "<row r=\"5\">" + cell + "</row><row r=\"3\">" + cell + "</row>";
        assertThat(refusal("back.xlsx", TestSpreadsheets.withSheetData(plain, backwards)))
                .isEqualTo(Reason.DAMAGED);
        assertThat(
                        refusal(
                                "zero.xlsx",
                                TestSpreadsheets.withSheetData(
                                        plain, "<row r=\"0\">" + cell + "</row>")))
                .isEqualTo(Reason.DAMAGED);
    }

    @Test
    void BR02_errorsFromTheSinkPassThroughBothReaders() throws Exception {
        Map<String, byte[]> files =
                Map.of(
                        "p.xlsx",
                        TestSpreadsheets.xlsx(List.of(List.of("A"))),
                        "p.csv",
                        TestSpreadsheets.csv("A\n"));
        for (var entry : files.entrySet()) {
            Path path = file(entry.getKey(), entry.getValue());
            assertThatThrownBy(() ->
                            reader.read(
                                    path,
                                    reader.detect(path, entry.getKey()),
                                    (n, c) -> {
                                        throw new IllegalStateException("stop: time budget");
                                    }))
                    .as(entry.getKey())
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("stop: time budget");
        }
    }

    @Test
    void BR02_checkpointRunsWhileTextsAreReadBeforeAnyRow() throws Exception {
        List<List<Object>> rows = new ArrayList<>();
        for (int i = 0; i < 5_000; i++) {
            rows.add(List.of("shared text number " + i)); // ~100 KB of shared strings
        }
        Path file = file("texts.xlsx", TestSpreadsheets.xlsx(rows));
        int[] checkpoints = {0};
        int[] rowsSeen = {0};
        assertThatThrownBy(() ->
                        reader.read(
                                file,
                                reader.detect(file, "texts.xlsx"),
                                new dev.hossam.reporthub.ingestion.domain.RowSink() {
                                    @Override
                                    public boolean accept(int rowNo, List<RawCell> cells) {
                                        rowsSeen[0]++;
                                        return true;
                                    }

                                    @Override
                                    public void checkpoint() {
                                        if (++checkpoints[0] > 3) {
                                            throw new IllegalStateException("budget used up");
                                        }
                                    }
                                }))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("budget used up");
        assertThat(rowsSeen[0]).isZero(); // stopped while the shared texts were read
    }

    @Test
    void BR02_cellsMustGoLeftToRightOnce() throws Exception {
        byte[] plain = TestSpreadsheets.xlsx(List.of(List.of("Date")));
        String repeated = "<row r=\"1\"><c r=\"A1\"><v>1</v></c><c r=\"A1\"><v>2</v></c></row>";
        assertThat(refusal("rep.xlsx", TestSpreadsheets.withSheetData(plain, repeated)))
                .isEqualTo(Reason.DAMAGED);
        String backwards = "<row r=\"1\"><c r=\"B1\"><v>1</v></c><c r=\"A1\"><v>2</v></c></row>";
        assertThat(refusal("bwd.xlsx", TestSpreadsheets.withSheetData(plain, backwards)))
                .isEqualTo(Reason.DAMAGED);
        // without references the cells are consecutive, up to Excel's last column
        String noRefs = "<row r=\"1\">" + "<c/>".repeat(16_385) + "</row>";
        assertThat(refusal("wide.xlsx", TestSpreadsheets.withSheetData(plain, noRefs)))
                .isEqualTo(Reason.DAMAGED);
    }

    @Test
    void columnReferencesBecomePositions() {
        assertThat(XlsxRowReader.columnIndex("A1")).isZero();
        assertThat(XlsxRowReader.columnIndex("Z9")).isEqualTo(25);
        assertThat(XlsxRowReader.columnIndex("AA10")).isEqualTo(26);
        assertThat(XlsxRowReader.columnIndex("XFD1")).isEqualTo(16_383);
        assertThat(XlsxRowReader.columnIndex("XFE1")).isEqualTo(-1);
    }
}
