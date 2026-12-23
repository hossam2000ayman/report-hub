package dev.hossam.reporthub.ingestion.domain;

/**
 * The file can't be read as an upload at all (BR-02), before any row is checked. Nothing is stored;
 * the API answers 415, or 413 for {@link Reason#TOO_MUCH_DATA}.
 */
public class UnreadableFileException extends Exception {

    /** Why, with the English hint the user sees. The SPA translates {@code reason}. */
    public enum Reason {
        WRONG_TYPE("Upload an Excel workbook (.xlsx) or a CSV UTF-8 file (.csv)."),
        OLD_OR_ENCRYPTED(
                "This is an old Excel file (.xls) or a password-protected workbook. Save it as an"
                        + " Excel Workbook (.xlsx) without a password."),
        STRICT_OOXML(
                "This workbook is saved as \"Strict Open XML\". Save it as a normal Excel Workbook"
                        + " (.xlsx)."),
        DAMAGED("The file is damaged or isn't a real .xlsx or .csv file."),
        BAD_ENCODING("The CSV isn't UTF-8. In Excel, save it as \"CSV UTF-8\"."),
        TOO_MANY_COLUMNS(
                "The file has values in more than 1,024 columns. Remove the extra columns."),
        TOO_MUCH_DATA("The file holds too much data to check. Split it into smaller files.");

        private final String hint;

        Reason(String hint) {
            this.hint = hint;
        }

        public String hint() {
            return hint;
        }
    }

    private final Reason reason;

    public UnreadableFileException(Reason reason) {
        this(reason, reason.hint());
    }

    public UnreadableFileException(Reason reason, String detail) {
        super(detail, null, false, false); // an expected answer, not a bug: no stack trace
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
