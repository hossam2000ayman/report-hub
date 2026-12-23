package dev.hossam.reporthub.ingestion.domain;

import dev.hossam.reporthub.datasets.domain.TemplateColumn;
import dev.hossam.reporthub.ingestion.domain.CellParser.Result;
import dev.hossam.reporthub.ingestion.domain.HeaderMatcher.Slot;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Checks one data row against the template: type, required, min/max (inclusive), BR-10 dates inside
 * the month, text length, and values under no header. Every problem of the row is reported.
 */
final class RowValidator {

    private final List<Slot> slots;
    private final List<TemplateColumn> columns;
    private final YearMonth month;

    RowValidator(List<Slot> slots, List<TemplateColumn> columns, YearMonth month) {
        this.slots = slots;
        this.columns = List.copyOf(columns);
        this.month = month;
    }

    /** The parsed row, or empty if it has problems (they went to {@code errors}). */
    Optional<ParsedRow> validate(int rowNo, List<RawCell> cells, ErrorCollector errors) {
        int before = errors.total();
        Map<String, Object> byKey = new HashMap<>();
        int width = Math.max(cells.size(), slots.size());
        for (int i = 0; i < width; i++) {
            RawCell cell = i < cells.size() ? cells.get(i) : null;
            Slot slot = i < slots.size() ? slots.get(i) : null;
            if (slot == null) {
                if (!CellParser.isBlank(cell)) {
                    errors.add(
                            new UploadProblem(
                                    rowNo,
                                    columnLetter(i),
                                    "EXTRA_VALUE",
                                    "value in a column without a header",
                                    cell.display()));
                }
                continue;
            }
            TemplateColumn column = slot.column();
            switch (CellParser.parse(column.type(), cell)) {
                case Result.Empty _ -> {
                    if (column.required()) {
                        errors.add(
                                new UploadProblem(
                                        rowNo, slot.fileHeader(), "REQUIRED", "is required", null));
                    }
                }
                case Result.Problem p ->
                        errors.add(
                                new UploadProblem(
                                        rowNo,
                                        slot.fileHeader(),
                                        p.code(),
                                        p.message(),
                                        cell.display()));
                case Result.Ok ok -> {
                    Result.Problem broken = ruleProblem(column, ok.value());
                    if (broken == null) {
                        byKey.put(column.key(), ok.value());
                    } else {
                        errors.add(
                                new UploadProblem(
                                        rowNo,
                                        slot.fileHeader(),
                                        broken.code(),
                                        broken.message(),
                                        cell.display()));
                    }
                }
            }
        }
        if (errors.total() != before) {
            return Optional.empty();
        }
        Map<String, Object> inTemplateOrder = new LinkedHashMap<>();
        for (TemplateColumn column : columns) {
            Object value = byKey.get(column.key());
            if (value != null) {
                inTemplateOrder.put(column.key(), value);
            }
        }
        return Optional.of(new ParsedRow(rowNo, inTemplateOrder));
    }

    /** The rule a well-typed value breaks, or {@code null} if it keeps them all. */
    private Result.Problem ruleProblem(TemplateColumn column, Object value) {
        if (value instanceof BigDecimal number) {
            if (column.min() != null && number.compareTo(column.min()) < 0) {
                return new Result.Problem(
                        "BELOW_MIN", "must be at least " + CellParser.plain(column.min()));
            }
            if (column.max() != null && number.compareTo(column.max()) > 0) {
                return new Result.Problem(
                        "ABOVE_MAX", "must be at most " + CellParser.plain(column.max()));
            }
        } else if (value instanceof LocalDate date && !YearMonth.from(date).equals(month)) {
            return new Result.Problem(
                    "DATE_OUTSIDE_MONTH", "date must be inside " + month); // BR-10
        }
        return null;
    }

    /** Spreadsheet letters for a zero-based position: 0 → A, 25 → Z, 26 → AA. */
    static String columnLetter(int index) {
        StringBuilder letters = new StringBuilder();
        for (int n = index + 1; n > 0; n = (n - 1) / 26) {
            letters.insert(0, (char) ('A' + (n - 1) % 26));
        }
        return letters.toString();
    }
}
