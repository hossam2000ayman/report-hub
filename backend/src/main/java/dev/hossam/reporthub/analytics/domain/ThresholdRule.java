package dev.hossam.reporthub.analytics.domain;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * US-13 input rules (spec F7 D-2). {@code ABOVE} (too high is bad) needs warning &lt; critical;
 * {@code BELOW} (too low is bad) needs warning &gt; critical. Equal values are refused: an empty
 * warning band is almost always a typo.
 */
public final class ThresholdRule {

    /** Same bound as uploaded numbers (spec F4 D-4). */
    private static final int MAX_INTEGER_DIGITS = 15;

    private ThresholdRule() {}

    /** One field problem, e.g. {@code criticalValue} / {@code WRONG_ORDER}. */
    public record Violation(String field, String code) {}

    /** Every problem found; empty = valid. */
    public static List<Violation> check(String direction, BigDecimal warning, BigDecimal critical) {
        List<Violation> problems = new ArrayList<>();
        Threshold.Direction dir = null;
        if (direction == null || direction.isBlank()) {
            problems.add(new Violation("direction", "REQUIRED"));
        } else {
            try {
                dir = Threshold.Direction.valueOf(direction.strip());
            } catch (IllegalArgumentException e) {
                problems.add(new Violation("direction", "INVALID"));
            }
        }
        boolean warningOk = value("warningValue", warning, problems);
        boolean criticalOk = value("criticalValue", critical, problems);
        if (dir != null && warningOk && criticalOk) {
            int c = warning.compareTo(critical);
            boolean ordered = dir == Threshold.Direction.ABOVE ? c < 0 : c > 0;
            if (!ordered) {
                problems.add(new Violation("criticalValue", "WRONG_ORDER"));
            }
        }
        return problems;
    }

    /**
     * @throws IllegalArgumentException if {@link #check} finds a problem
     */
    public static Threshold parse(String direction, BigDecimal warning, BigDecimal critical) {
        List<Violation> problems = check(direction, warning, critical);
        if (!problems.isEmpty()) {
            throw new IllegalArgumentException("Invalid threshold: " + problems);
        }
        return new Threshold(
                Threshold.Direction.valueOf(direction.strip()),
                warning.stripTrailingZeros(),
                critical.stripTrailingZeros());
    }

    private static boolean value(String field, BigDecimal value, List<Violation> problems) {
        if (value == null) {
            problems.add(new Violation(field, "REQUIRED"));
            return false;
        }
        if (value.precision() - value.scale() > MAX_INTEGER_DIGITS) {
            problems.add(new Violation(field, "INVALID"));
            return false;
        }
        return true;
    }
}
