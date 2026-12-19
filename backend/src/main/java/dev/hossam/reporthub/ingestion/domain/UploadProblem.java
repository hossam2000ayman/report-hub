package dev.hossam.reporthub.ingestion.domain;

/**
 * One entry of a rejected upload's {@code errors[]} (spec F4 §5, api-conventions row codes).
 *
 * @param row the file's own row number (header = 1, as in Excel); {@code null} for a problem with
 *     the whole file, e.g. {@code NO_ROWS}
 * @param column the header as the file wrote it, a template header for a missing column, or a
 *     spreadsheet letter for a value under no header; {@code null} for a file problem
 * @param code stable code the SPA translates, e.g. {@code NOT_A_NUMBER}
 * @param message the English text, e.g. "must be a number"
 * @param value the bad cell, at most {@link #MAX_VALUE} characters, so the user finds it; {@code
 *     null} for header and file problems and for empty cells
 */
public record UploadProblem(Integer row, String column, String code, String message, String value) {

    /** A hint to find the cell, not a copy of it: the response stays small. */
    public static final int MAX_VALUE = 50;

    /** A file header can be any length; errors quote at most this much of it. */
    public static final int MAX_COLUMN = 100;

    public UploadProblem {
        value = shortened(value, MAX_VALUE);
        column = shortened(column, MAX_COLUMN);
    }

    private static String shortened(String text, int max) {
        if (text == null || text.codePointCount(0, text.length()) <= max) {
            return text;
        }
        return text.substring(0, text.offsetByCodePoints(0, max));
    }

    static UploadProblem file(String code, String message) {
        return new UploadProblem(null, null, code, message, null);
    }
}
