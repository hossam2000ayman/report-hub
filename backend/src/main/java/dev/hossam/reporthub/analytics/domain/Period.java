package dev.hossam.reporthub.analytics.domain;

import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import org.springframework.modulith.NamedInterface;

/**
 * The months a dashboard or report covers, both ends included (BR-07). The rules of spec F5 §2 are
 * here once, so the dashboard and the PDF (F6) refuse exactly the same periods.
 */
@NamedInterface("model")
public record Period(YearMonth from, YearMonth to) {

    /** Spec F5 D-3: bounds the answer and the charts; the demo has 24 months. */
    public static final int MAX_MONTHS = 36;

    private static final Pattern MONTH = Pattern.compile("\\d{4}-(0[1-9]|1[0-2])");

    public Period {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        if (from.isAfter(to)) {
            throw new IllegalArgumentException("from after to");
        }
    }

    /** One problem with one field, e.g. {@code to} / {@code FUTURE_MONTH}. */
    public record Violation(String field, String code) {}

    /** Every problem found, so the client can show them all at once. */
    public static final class InvalidPeriodException extends RuntimeException {
        private final List<Violation> violations;

        InvalidPeriodException(List<Violation> violations) {
            super("Invalid period: " + violations);
            this.violations = List.copyOf(violations);
        }

        public List<Violation> violations() {
            return violations;
        }
    }

    /**
     * @param currentMonth today's month in the company time zone (BR-07)
     * @throws InvalidPeriodException REQUIRED / INVALID per field; FROM_AFTER_TO on {@code from};
     *     FUTURE_MONTH and PERIOD_TOO_LONG on {@code to}
     */
    public static Period parse(String fromRaw, String toRaw, YearMonth currentMonth) {
        List<Violation> problems = new ArrayList<>();
        YearMonth from = month("from", fromRaw, problems);
        YearMonth to = month("to", toRaw, problems);
        if (from != null && to != null) {
            if (from.isAfter(to)) {
                problems.add(new Violation("from", "FROM_AFTER_TO"));
            } else if (ChronoUnit.MONTHS.between(from, to) + 1 > MAX_MONTHS) {
                problems.add(new Violation("to", "PERIOD_TOO_LONG"));
            }
            if (to.isAfter(currentMonth)) {
                problems.add(new Violation("to", "FUTURE_MONTH"));
            }
        }
        if (!problems.isEmpty()) {
            throw new InvalidPeriodException(problems);
        }
        return new Period(from, to);
    }

    public int months() {
        return (int) ChronoUnit.MONTHS.between(from, to) + 1;
    }

    public boolean contains(YearMonth month) {
        return !month.isBefore(from) && !month.isAfter(to);
    }

    private static YearMonth month(String field, String raw, List<Violation> problems) {
        if (raw == null || raw.isBlank()) {
            problems.add(new Violation(field, "REQUIRED"));
            return null;
        }
        String value = raw.strip();
        if (MONTH.matcher(value).matches()) {
            try {
                return YearMonth.parse(value);
            } catch (DateTimeParseException e) {
                // reported below
            }
        }
        problems.add(new Violation(field, "INVALID"));
        return null;
    }
}
