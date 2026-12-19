package dev.hossam.reporthub.ingestion.domain;

import dev.hossam.reporthub.datasets.domain.ColumnType;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.regex.Pattern;

/**
 * Turns one cell into a typed value for its column, or says why it can't (spec F4 D-4). No
 * guessing: a number uses {@code .} for decimals and has no thousands separators; a date is a real
 * Excel date or text {@code yyyy-MM-dd}. Arabic keyboards work: Arabic-Indic digits are read as
 * digits.
 */
public final class CellParser {

    /** BR-02 / spec §2: longer texts are refused, not cut. */
    public static final int MAX_TEXT = 500;

    /** A double is exact to about 15 digits; a bigger number would be stored wrong. */
    static final int MAX_INTEGER_DIGITS = 15;

    /** Extra decimals beyond this are rounded half-up (doubles carry noise down there). */
    static final int MAX_DECIMALS = 10;

    private static final Pattern NUMBER = Pattern.compile("[+-]?(\\d+(\\.\\d+)?|\\.\\d+)");
    private static final Pattern TIME = Pattern.compile("\\d{2}:\\d{2}(:\\d{2}(\\.\\d{1,9})?)?");
    private static final DateTimeFormatter ISO_DATE =
            DateTimeFormatter.ofPattern("uuuu-MM-dd").withResolverStyle(ResolverStyle.STRICT);

    private CellParser() {}

    /** The outcome for one cell. */
    public sealed interface Result {
        /** Nothing in the cell (after trimming and cleaning). */
        record Empty() implements Result {}

        /**
         * @param value {@link BigDecimal} (NUMBER), {@link LocalDate} (DATE) or {@link String}
         *     (TEXT)
         */
        record Ok(Object value) implements Result {}

        /** A row error code of api-conventions and its English message. */
        record Problem(String code, String message) implements Result {}
    }

    private static final Result EMPTY = new Result.Empty();

    public static Result parse(ColumnType type, RawCell cell) {
        if (cell == null) {
            return EMPTY;
        }
        return switch (type) {
            case NUMBER -> number(cell);
            case DATE -> date(cell);
            case TEXT -> text(cell);
        };
    }

    private static Result number(RawCell cell) {
        return switch (cell) {
            case RawCell.Numeric n ->
                    n.decimal().map(CellParser::checked).orElseGet(CellParser::notANumber);
            case RawCell.ExcelDate _ -> notANumber();
            case RawCell.Text t -> {
                String s = normalizeDigits(cleaned(t.text()));
                if (s.isEmpty()) {
                    yield EMPTY;
                }
                yield NUMBER.matcher(s).matches() ? checked(new BigDecimal(s)) : notANumber();
            }
        };
    }

    private static Result checked(BigDecimal value) {
        int integerDigits = value.precision() - value.scale();
        if (integerDigits > MAX_INTEGER_DIGITS) {
            return new Result.Problem(
                    "NOT_A_NUMBER", "must be a number with at most 15 digits before the point");
        }
        BigDecimal rounded =
                value.scale() > MAX_DECIMALS
                        ? value.setScale(MAX_DECIMALS, RoundingMode.HALF_UP)
                        : value;
        return new Result.Ok(normal(rounded));
    }

    private static Result date(RawCell cell) {
        return switch (cell) {
            case RawCell.ExcelDate d -> new Result.Ok(d.date());
            case RawCell.Numeric _ -> notADate(); // a "General" cell holding a serial number
            case RawCell.Text t -> {
                String s = normalizeDigits(cleaned(t.text()));
                if (s.isEmpty()) {
                    yield EMPTY;
                }
                yield isoDate(s);
            }
        };
    }

    private static Result isoDate(String s) {
        String datePart = s;
        if (s.length() > 10) {
            char separator = s.charAt(10);
            if ((separator != 'T' && separator != ' ')
                    || !TIME.matcher(s.substring(11)).matches()) {
                return notADate();
            }
            datePart = s.substring(0, 10);
            if (!validTime(s.substring(11))) {
                return notADate();
            }
        }
        try {
            return new Result.Ok(LocalDate.parse(datePart, ISO_DATE));
        } catch (DateTimeParseException e) {
            return notADate();
        }
    }

    private static boolean validTime(String time) {
        int hours = Integer.parseInt(time.substring(0, 2));
        int minutes = Integer.parseInt(time.substring(3, 5));
        int seconds = time.length() >= 8 ? Integer.parseInt(time.substring(6, 8)) : 0;
        return hours < 24 && minutes < 60 && seconds < 60;
    }

    private static Result text(RawCell cell) {
        String s =
                switch (cell) {
                    case RawCell.Text t ->
                            cleaned(t.text()).isEmpty()
                                    ? ""
                                    : withoutControlCharacters(t.text()).strip();
                    case RawCell.Numeric n -> n.display();
                    case RawCell.ExcelDate d -> d.display();
                };
        if (s.isEmpty()) {
            return EMPTY;
        }
        if (s.codePointCount(0, s.length()) > MAX_TEXT) {
            return new Result.Problem("TEXT_TOO_LONG", "must be at most 500 characters");
        }
        return new Result.Ok(s);
    }

    /** Plain decimal text without exponent or trailing zeros, e.g. {@code 30} or {@code -0.5}. */
    static String plain(BigDecimal value) {
        return normal(value).toPlainString();
    }

    private static BigDecimal normal(BigDecimal value) {
        BigDecimal stripped = value.stripTrailingZeros();
        return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
    }

    /** True when a cell holds nothing a parser would read (spaces, invisible or control chars). */
    static boolean isBlank(RawCell cell) {
        return cell == null || (cell instanceof RawCell.Text t && cleaned(t.text()).isEmpty());
    }

    /** Trimmed, without control characters and bidi marks: what a number or date is read from. */
    private static String cleaned(String s) {
        return stripInvisible(withoutControlCharacters(s));
    }

    /**
     * Removes control characters except tab and line breaks. PostgreSQL {@code jsonb} refuses
     * {@code \u0000}, and the others are copy-paste noise nobody can see.
     */
    private static String withoutControlCharacters(String s) {
        StringBuilder b = new StringBuilder(s.length());
        s.codePoints()
                .filter(c -> c == '\t' || c == '\n' || c == '\r' || !Character.isISOControl(c))
                .forEach(b::appendCodePoint);
        return b.toString();
    }

    /** Trims spaces (incl. non-breaking ones) and removes bidi marks anywhere. */
    private static String stripInvisible(String s) {
        StringBuilder b = new StringBuilder(s.length());
        s.codePoints().filter(c -> !isBidiMark(c)).forEach(b::appendCodePoint);
        return b.toString()
                .replace('\u00A0', ' ')
                .replace('\u2007', ' ')
                .replace('\u202F', ' ')
                .strip();
    }

    private static boolean isBidiMark(int c) {
        return c == 0x200E
                || c == 0x200F
                || c == 0x061C
                || (c >= 0x202A && c <= 0x202E)
                || (c >= 0x2066 && c <= 0x2069);
    }

    /** Arabic-Indic and Persian digits to ASCII; Arabic decimal point and the minus sign too. */
    private static String normalizeDigits(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '\u0660' && c <= '\u0669') {
                b.append((char) ('0' + (c - '\u0660')));
            } else if (c >= '\u06F0' && c <= '\u06F9') {
                b.append((char) ('0' + (c - '\u06F0')));
            } else if (c == '\u066B') {
                b.append('.');
            } else if (c == '\u2212') {
                b.append('-');
            } else {
                b.append(c);
            }
        }
        return b.toString();
    }

    private static Result notANumber() {
        return new Result.Problem("NOT_A_NUMBER", "must be a number");
    }

    private static Result notADate() {
        return new Result.Problem("NOT_A_DATE", "must be a date like 2026-10-31");
    }
}
