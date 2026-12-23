package dev.hossam.reporthub.analytics.domain;

import dev.hossam.reporthub.datasets.domain.Aggregation;
import dev.hossam.reporthub.datasets.domain.CompareOp;
import dev.hossam.reporthub.datasets.domain.KpiDefinition;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;
import java.util.Optional;

/**
 * Computes one KPI over the rows of one upload, one value at a time, so 50,000 rows need no memory
 * (US-04, US-09). Empty cells are ignored by every aggregation; a KPI with no values at all has no
 * result for that month (spec F4 §2).
 */
public final class KpiAccumulator {

    /** Stored scale of a KPI value (spec F4 §6). */
    public static final int SCALE = 4;

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final KpiDefinition kpi;
    private long count;
    private long outside;
    private BigDecimal sum = BigDecimal.ZERO;
    private BigDecimal min;
    private BigDecimal max;

    public KpiAccumulator(KpiDefinition kpi) {
        this.kpi = Objects.requireNonNull(kpi, "kpi");
        if (kpi.aggregation() == Aggregation.PCT_OUTSIDE
                && (kpi.rowLimitOp() == null || kpi.rowLimitValue() == null)) {
            throw new IllegalArgumentException("PCT_OUTSIDE needs a row limit: " + kpi.code());
        }
    }

    /**
     * @param cell the stored value as text ({@code null} = empty). Rows were validated on upload,
     *     so a NUMBER column holds plain decimals; COUNT only looks at presence.
     */
    public void add(String cell) {
        if (cell == null || cell.isEmpty()) {
            return;
        }
        count++;
        if (kpi.aggregation() == Aggregation.COUNT) {
            return;
        }
        BigDecimal value = new BigDecimal(cell);
        switch (kpi.aggregation()) {
            case AVG, SUM -> sum = sum.add(value);
            case MIN -> min = min == null || value.compareTo(min) < 0 ? value : min;
            case MAX -> max = max == null || value.compareTo(max) > 0 ? value : max;
            case PCT_OUTSIDE -> {
                if (isOutside(value, kpi.rowLimitOp(), kpi.rowLimitValue())) {
                    outside++;
                }
            }
            case COUNT -> throw new AssertionError("handled above");
        }
    }

    public Optional<KpiResult> result() {
        if (count == 0) {
            return Optional.empty();
        }
        BigDecimal n = BigDecimal.valueOf(count);
        return Optional.of(
                switch (kpi.aggregation()) {
                    case AVG -> new KpiResult(sum.divide(n, SCALE, RoundingMode.HALF_UP), sum, n);
                    case SUM -> new KpiResult(scaled(sum), sum, null);
                    case MIN -> new KpiResult(scaled(min), min, null);
                    case MAX -> new KpiResult(scaled(max), max, null);
                    case COUNT -> new KpiResult(scaled(n), n, null);
                    case PCT_OUTSIDE -> {
                        BigDecimal out = BigDecimal.valueOf(outside);
                        yield new KpiResult(
                                out.multiply(HUNDRED).divide(n, SCALE, RoundingMode.HALF_UP),
                                out,
                                n);
                    }
                });
    }

    static boolean isOutside(BigDecimal value, CompareOp op, BigDecimal limit) {
        int c = value.compareTo(limit);
        return switch (op) {
            case GT -> c > 0;
            case GTE -> c >= 0;
            case LT -> c < 0;
            case LTE -> c <= 0;
        };
    }

    private static BigDecimal scaled(BigDecimal value) {
        return value.setScale(SCALE, RoundingMode.HALF_UP);
    }
}
