package dev.hossam.reporthub.ingestion;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Random;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.poifs.crypt.EncryptionInfo;
import org.apache.poi.poifs.crypt.EncryptionMode;
import org.apache.poi.poifs.crypt.Encryptor;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * Builds upload files in memory for tests (spec F4 §6 fixtures), so no binary blobs live in git and
 * every fixture shows how it was made.
 */
public final class TestSpreadsheets {

    private TestSpreadsheets() {}

    /** A formula cell; {@code calculated = false} leaves it without a cached result. */
    public record Formula(String expression, boolean calculated) {}

    /**
     * One-sheet xlsx. Values: {@link String} (shared string), {@link Number}, {@link LocalDate}
     * (date-formatted number), {@link Formula}, {@code null} (no cell).
     */
    public static byte[] xlsx(List<List<Object>> rows) {
        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            fill(wb, wb.createSheet("Data"), rows);
            return write(wb);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Two sheets; {@code junkFirst} moves the junk sheet to the front of the workbook order. */
    public static byte[] xlsxTwoSheets(
            List<List<Object>> data, List<List<Object>> junk, boolean junkFirst) {
        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            fill(wb, wb.createSheet("Data"), data);
            fill(wb, wb.createSheet("Junk"), junk);
            if (junkFirst) {
                wb.setSheetOrder("Junk", 0);
            }
            return write(wb);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** An xlsx in the 1904 date system (old Mac Excel): its date serials differ by 1,462 days. */
    public static byte[] xlsx1904(List<List<Object>> rows) {
        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            wb.getCTWorkbook().addNewWorkbookPr().setDate1904(true);
            fill(wb, wb.createSheet("Data"), rows);
            return write(wb);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static byte[] csv(String text, boolean bom, Charset charset) {
        byte[] body = text.getBytes(charset);
        if (!bom) {
            return body;
        }
        byte[] withBom = new byte[body.length + 3];
        withBom[0] = (byte) 0xEF;
        withBom[1] = (byte) 0xBB;
        withBom[2] = (byte) 0xBF;
        System.arraycopy(body, 0, withBom, 3, body.length);
        return withBom;
    }

    public static byte[] csv(String text) {
        return csv(text, false, StandardCharsets.UTF_8);
    }

    /** An old Excel 97-2003 workbook. */
    public static byte[] xls() {
        try (HSSFWorkbook wb = new HSSFWorkbook()) {
            wb.createSheet("Data").createRow(0).createCell(0).setCellValue("Date");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** A real password-protected xlsx: Excel wraps it, encrypted, in an OLE2 container. */
    public static byte[] encryptedXlsx(byte[] xlsx) {
        try (POIFSFileSystem fs = new POIFSFileSystem()) {
            EncryptionInfo info = new EncryptionInfo(EncryptionMode.agile);
            Encryptor encryptor = info.getEncryptor();
            encryptor.confirmPassword("secret-123");
            try (OPCPackage pkg = OPCPackage.open(new ByteArrayInputStream(xlsx));
                    OutputStream os = encryptor.getDataStream(fs)) {
                pkg.save(os);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            fs.writeFilesystem(out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** The same workbook marked as "Strict Open XML" (its package relationship namespace). */
    public static byte[] strictXlsx(byte[] xlsx) {
        return rewriteZip(
                xlsx,
                "_rels/.rels",
                text ->
                        text.replace(
                                "http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument",
                                "http://purl.oclc.org/ooxml/officeDocument/relationships/officeDocument"));
    }

    /** An xlsx whose sheet unpacks to ~ 1,000× its packed size: a zip bomb. */
    public static byte[] zipBombXlsx(byte[] xlsx) {
        StringBuilder sheet =
                new StringBuilder(
                        "<?xml version=\"1.0\" encoding=\"UTF-8\"?><worksheet"
                                + " xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>");
        String row = "<row><c t=\"inlineStr\"><is><t>" + "a".repeat(1000) + "</t></is></c></row>";
        sheet.append(row.repeat(20_000)).append("</sheetData></worksheet>");
        String bomb = sheet.toString();
        return rewriteZip(xlsx, "xl/worksheets/sheet1.xml", text -> bomb);
    }

    /**
     * Random hex in an XML comment: it barely compresses (about 2×), so POI's inflate-ratio guard
     * doesn't see it, yet the part is big. Threat model: memory exhaustion through metadata parts
     * that POI parses into a DOM tree before any streaming cap applies.
     */
    public static String randomComment(int chars) {
        java.util.SplittableRandom random = new java.util.SplittableRandom(7);
        StringBuilder text = new StringBuilder(chars + 10).append("<!--");
        while (text.length() < chars) {
            text.append(Integer.toHexString(random.nextInt()));
        }
        return text.append("-->").toString();
    }

    /** The workbook with {@code count} extra, tiny entries (a zip with very many parts). */
    public static byte[] withExtraEntries(byte[] xlsx, int count) {
        return withEntries(xlsx, count, i -> "customXml/item" + i + ".xml", i -> "<a/>", null);
    }

    /**
     * The workbook plus extra entries named and filled by the given functions, and an optional
     * archive comment (e.g. bytes that look like a second end-of-central-directory record).
     */
    public static byte[] withEntries(
            byte[] xlsx,
            int count,
            java.util.function.IntFunction<String> name,
            java.util.function.IntFunction<String> content,
            String comment) {
        try (var in = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(xlsx));
                var bytes = new java.io.ByteArrayOutputStream();
                var out = new java.util.zip.ZipOutputStream(bytes)) {
            for (var e = in.getNextEntry(); e != null; e = in.getNextEntry()) {
                out.putNextEntry(new java.util.zip.ZipEntry(e.getName()));
                in.transferTo(out);
                out.closeEntry();
            }
            for (int i = 0; i < count; i++) {
                out.putNextEntry(new java.util.zip.ZipEntry(name.apply(i)));
                out.write(content.apply(i).getBytes(java.nio.charset.StandardCharsets.UTF_8));
                out.closeEntry();
            }
            if (comment != null) {
                out.setComment(comment);
            }
            out.finish();
            return bytes.toByteArray();
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    /** The workbook with its first sheet replaced by hand-written {@code <sheetData>} content. */
    public static byte[] withSheetData(byte[] xlsx, String sheetData) {
        String sheet =
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?><worksheet"
                        + " xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>"
                        + sheetData
                        + "</sheetData></worksheet>";
        return rewriteZip(xlsx, "xl/worksheets/sheet1.xml", text -> sheet);
    }

    /** The workbook with its first sheet part replaced by these exact bytes (any encoding). */
    public static byte[] withSheetBytes(byte[] xlsx, byte[] sheet) {
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(xlsx))) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ZipOutputStream out = new ZipOutputStream(bytes)) {
                for (ZipEntry entry; (entry = in.getNextEntry()) != null; ) {
                    byte[] content = in.readAllBytes();
                    out.putNextEntry(new ZipEntry(entry.getName()));
                    out.write(entry.getName().equals("xl/worksheets/sheet1.xml") ? sheet : content);
                    out.closeEntry();
                }
            }
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** A PDF renamed to .xlsx or .csv. */
    public static byte[] pdf() {
        byte[] bytes = new byte[2048];
        new Random(7).nextBytes(bytes);
        byte[] head = "%PDF-1.7\n".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(head, 0, bytes, 0, head.length);
        bytes[100] = 0;
        return bytes;
    }

    /**
     * Writes a big climate-like xlsx with the streaming writer (low memory in the test too): one
     * date column, {@code numberColumns} random numbers and {@code textColumns} random short texts.
     */
    public static void bigXlsx(Path target, int rows, int numberColumns, int textColumns) {
        Random random = new Random(42);
        try (SXSSFWorkbook wb = new SXSSFWorkbook(200);
                OutputStream out = Files.newOutputStream(target)) {
            wb.setCompressTempFiles(true);
            Sheet sheet = wb.createSheet("Data");
            CellStyle dateStyle = wb.createCellStyle();
            dateStyle.setDataFormat(wb.createDataFormat().getFormat("yyyy-mm-dd"));
            Row header = sheet.createRow(0);
            header.createCell(0).setCellValue("Date");
            for (int c = 0; c < numberColumns; c++) {
                header.createCell(1 + c).setCellValue("N" + c);
            }
            for (int c = 0; c < textColumns; c++) {
                header.createCell(1 + numberColumns + c).setCellValue("T" + c);
            }
            for (int r = 1; r <= rows; r++) {
                Row row = sheet.createRow(r);
                Cell date = row.createCell(0);
                date.setCellValue(LocalDate.of(2026, 10, 1 + (r % 31)));
                date.setCellStyle(dateStyle);
                for (int c = 0; c < numberColumns; c++) {
                    row.createCell(1 + c)
                            .setCellValue(Math.round(random.nextDouble() * 1_000_000) / 10_000.0);
                }
                for (int c = 0; c < textColumns; c++) {
                    row.createCell(1 + numberColumns + c)
                            .setCellValue(Long.toString(random.nextLong(), 36));
                }
            }
            wb.write(out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void fill(Workbook wb, Sheet sheet, List<List<Object>> rows) {
        CellStyle dateStyle = wb.createCellStyle();
        dateStyle.setDataFormat(wb.createDataFormat().getFormat("yyyy-mm-dd"));
        for (int r = 0; r < rows.size(); r++) {
            List<Object> values = rows.get(r);
            if (values == null) {
                continue; // no <row> element at all: an empty row
            }
            Row row = sheet.createRow(r);
            for (int c = 0; c < values.size(); c++) {
                Object value = values.get(c);
                if (value == null) {
                    continue;
                }
                Cell cell = row.createCell(c);
                switch (value) {
                    case String s -> cell.setCellValue(s);
                    case Number n -> cell.setCellValue(n.doubleValue());
                    case LocalDate d -> {
                        cell.setCellValue(d);
                        cell.setCellStyle(dateStyle);
                    }
                    case Formula f -> cell.setCellFormula(f.expression());
                    default -> throw new IllegalArgumentException("Unsupported " + value);
                }
            }
        }
        for (int r = 0; r < rows.size(); r++) {
            List<Object> values = rows.get(r);
            if (values == null) {
                continue;
            }
            for (int c = 0; c < values.size(); c++) {
                if (values.get(c) instanceof Formula f && f.calculated()) {
                    wb.getCreationHelper()
                            .createFormulaEvaluator()
                            .evaluateFormulaCell(sheet.getRow(r).getCell(c));
                }
            }
        }
    }

    private static byte[] write(Workbook wb) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        wb.write(out);
        return out.toByteArray();
    }

    public static byte[] rewriteZip(
            byte[] zip, String entryName, java.util.function.UnaryOperator<String> change) {
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ZipOutputStream out = new ZipOutputStream(bytes)) {
                for (ZipEntry entry; (entry = in.getNextEntry()) != null; ) {
                    byte[] content = in.readAllBytes();
                    if (entry.getName().equals(entryName)) {
                        content =
                                change.apply(new String(content, StandardCharsets.UTF_8))
                                        .getBytes(StandardCharsets.UTF_8);
                    }
                    out.putNextEntry(new ZipEntry(entry.getName()));
                    out.write(content);
                    out.closeEntry();
                }
            }
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
