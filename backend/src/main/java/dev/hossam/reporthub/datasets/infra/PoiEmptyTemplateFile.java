package dev.hossam.reporthub.datasets.infra;

import dev.hossam.reporthub.datasets.domain.ColumnType;
import dev.hossam.reporthub.datasets.domain.EmptyTemplateFile;
import dev.hossam.reporthub.datasets.domain.HeaderLanguage;
import dev.hossam.reporthub.datasets.domain.Template;
import dev.hossam.reporthub.datasets.domain.TemplateColumn;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.DataFormat;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.util.WorkbookUtil;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;

/**
 * The empty template file (US-05) with Apache POI. Plain {@code XSSFWorkbook}: one header row is
 * tiny, so streaming (SXSSF) would add nothing (spec F3 D-11).
 *
 * <p>Headers are written as string cells, never formulas (threat model: formula injection; the
 * domain also refuses headers starting with = + - @). Column styles help the person filling it in:
 * TEXT columns are text-formatted so Excel keeps leading zeros (00123), DATE columns show
 * yyyy-mm-dd.
 */
@Component
class PoiEmptyTemplateFile implements EmptyTemplateFile {

    private static final int MIN_WIDTH_CHARS = 12;
    private static final int MAX_WIDTH_CHARS = 50;

    @Override
    public byte[] write(Template template, HeaderLanguage language) {
        try (XSSFWorkbook workbook = new XSSFWorkbook();
                ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            String sheetName =
                    language == HeaderLanguage.AR ? template.nameAr() : template.nameEn();
            Sheet sheet = workbook.createSheet(WorkbookUtil.createSafeSheetName(sheetName));
            sheet.setRightToLeft(language == HeaderLanguage.AR);

            CellStyle header = headerStyle(workbook);
            DataFormat formats = workbook.createDataFormat();
            CellStyle text = workbook.createCellStyle();
            text.setDataFormat(formats.getFormat("@"));
            CellStyle date = workbook.createCellStyle();
            date.setDataFormat(formats.getFormat("yyyy-mm-dd"));

            Row row = sheet.createRow(0);
            List<TemplateColumn> columns = template.columns();
            for (int i = 0; i < columns.size(); i++) {
                TemplateColumn column = columns.get(i);
                String title = language.header(column);
                Cell cell = row.createCell(i);
                cell.setCellValue(title); // a string cell, never a formula
                cell.setCellStyle(header);
                int widthChars = Math.clamp(title.length() + 4L, MIN_WIDTH_CHARS, MAX_WIDTH_CHARS);
                sheet.setColumnWidth(i, widthChars * 256);
                if (column.type() == ColumnType.TEXT) {
                    sheet.setDefaultColumnStyle(i, text);
                } else if (column.type() == ColumnType.DATE) {
                    sheet.setDefaultColumnStyle(i, date);
                }
            }
            sheet.createFreezePane(0, 1); // the header row stays visible while scrolling

            workbook.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("could not write the empty template", e);
        }
    }

    private static CellStyle headerStyle(XSSFWorkbook workbook) {
        Font bold = workbook.createFont();
        bold.setBold(true);
        CellStyle style = workbook.createCellStyle();
        style.setFont(bold);
        return style;
    }
}
