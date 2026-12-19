package dev.hossam.reporthub.ingestion.domain;

import dev.hossam.reporthub.datasets.domain.TemplateColumn;
import java.time.YearMonth;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * One validation pass over a file, fed row by row by a streaming reader, so memory stays flat
 * whatever the file size (spec F4 §3, D-2). The same class runs pass 1 (validate only) and pass 2
 * (validate again and store the rows it returns).
 *
 * <p>Rules: the header is the first non-empty row; empty rows are skipped but keep their numbers
 * (D-7); rows aren't checked after a header problem (D-5); the 50,001st data row stops the pass
 * with one {@code TOO_MANY_ROWS} error (BR-02).
 */
public final class UploadValidator {

    /** BR-02. */
    public static final int MAX_ROWS = 50_000;

    /** CSV files get the delimiter check; xlsx has no delimiter. */
    public enum Format {
        XLSX,
        CSV
    }

    private final List<TemplateColumn> columns;
    private final YearMonth month;
    private final Format format;

    private ErrorCollector errors = new ErrorCollector();
    private RowValidator rows;
    private boolean headerSeen;
    private int dataRows;
    private int validRows;
    private boolean stopped;
    private UploadReport report;

    public UploadValidator(List<TemplateColumn> columns, YearMonth month, Format format) {
        if (columns.isEmpty()) {
            throw new IllegalArgumentException("A template has at least one column.");
        }
        this.columns = List.copyOf(columns);
        this.month = Objects.requireNonNull(month, "month");
        this.format = Objects.requireNonNull(format, "format");
    }

    /**
     * @param rowNo the file's row number, starting at 1
     * @return the parsed row if it is a valid data row; empty for the header, empty rows and rows
     *     with problems
     */
    public Optional<ParsedRow> accept(int rowNo, List<RawCell> cells) {
        if (stopped || report != null) {
            throw new IllegalStateException("The pass is over.");
        }
        if (cells.stream().allMatch(CellParser::isBlank)) {
            return Optional.empty();
        }
        if (!headerSeen) {
            headerSeen = true;
            header(rowNo, cells);
            return Optional.empty();
        }
        dataRows++;
        if (dataRows > MAX_ROWS) {
            errors = new ErrorCollector(); // the file must be split anyway: row errors are noise
            errors.add(
                    new UploadProblem(
                            rowNo,
                            null,
                            "TOO_MANY_ROWS",
                            "the file has more than 50,000 rows",
                            null));
            stopped = true;
            return Optional.empty();
        }
        if (rows == null) {
            return Optional.empty(); // header problems: rows aren't checked (D-5)
        }
        Optional<ParsedRow> row = rows.validate(rowNo, cells, errors);
        if (row.isPresent()) {
            validRows++;
        }
        return row;
    }

    /** True once the reader should stop reading (too many rows). */
    public boolean stopped() {
        return stopped;
    }

    public UploadReport finish() {
        if (report == null) {
            if (!headerSeen) {
                for (TemplateColumn column : columns) {
                    errors.add(
                            new UploadProblem(
                                    1,
                                    column.headerEn(),
                                    "HEADER_MISSING",
                                    "column is missing",
                                    null));
                }
            } else if (rows != null && dataRows == 0) {
                errors.add(UploadProblem.file("NO_ROWS", "the file has no data rows"));
            }
            report = new UploadReport(validRows, errors.kept(), errors.total(), errors.truncated());
        }
        return report;
    }

    private void header(int rowNo, List<RawCell> cells) {
        if (format == Format.CSV && looksSemicolonSeparated(cells)) {
            errors.add(
                    new UploadProblem(
                            rowNo,
                            null,
                            "WRONG_DELIMITER",
                            "columns must be separated by commas (save as \"CSV UTF-8\")",
                            null));
            return;
        }
        HeaderMatcher.Match match = HeaderMatcher.match(columns, rowNo, cells);
        match.problems().forEach(errors::add);
        if (match.problems().isEmpty()) {
            rows = new RowValidator(match.slots(), columns, month);
        }
    }

    /** European Excel saves "CSV" with semicolons: the whole header lands in one cell. */
    private boolean looksSemicolonSeparated(List<RawCell> cells) {
        long filled = cells.stream().filter(c -> !CellParser.isBlank(c)).count();
        return columns.size() > 1
                && filled == 1
                && cells.stream()
                        .filter(c -> !CellParser.isBlank(c))
                        .anyMatch(c ->
                                c.display().indexOf(';') >= 0 || c.display().indexOf('\t') >= 0);
    }
}
