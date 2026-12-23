package dev.hossam.reporthub.analytics.domain;

import dev.hossam.reporthub.datasets.domain.Aggregation;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.Optional;

/**
 * Spec F5 D-1: one KPI over several sites and months. An average of monthly averages is wrong when
 * the months have different row counts (20 °C over 3,000 readings and 30 °C over 1,000 is 22.5, not
 * 25), so the stored parts are added up and divided once. Cards, trend points, site bars and the
 * PDF all use this one rule.
 */
public final class KpiRollup {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private KpiRollup() {}

    /** Combines stored monthly results; empty if there are none. */
    public static Optional<BigDecimal> combine(
            Aggregation aggregation, Collection<KpiResult> results) {
        return value(aggregation, KpiTotals.of(results));
    }

    /**
     * @param totals null = no value in the group
     * @return the rolled-up value at the stored scale ({@link KpiAccumulator#SCALE}, {@code
     *     HALF_UP}); empty if there is nothing to divide by
     */
    public static Optional<BigDecimal> value(Aggregation aggregation, KpiTotals totals) {
        if (totals == null) {
            return Optional.empty();
        }
        return switch (aggregation) {
            case AVG -> divide(totals.sumA(), totals.sumB());
            case PCT_OUTSIDE -> divide(totals.sumA().multiply(HUNDRED), totals.sumB());
            case SUM, COUNT -> Optional.of(scaled(totals.sumA()));
            case MIN -> Optional.of(scaled(totals.minA()));
            case MAX -> Optional.of(scaled(totals.maxA()));
        };
    }

    private static Optional<BigDecimal> divide(BigDecimal top, BigDecimal bottom) {
        if (bottom == null || bottom.signum() == 0) {
            return Optional.empty(); // V7 keeps part_b > 0; only a broken row could get here
        }
        return Optional.of(top.divide(bottom, KpiAccumulator.SCALE, RoundingMode.HALF_UP));
    }

    private static BigDecimal scaled(BigDecimal value) {
        return value.setScale(KpiAccumulator.SCALE, RoundingMode.HALF_UP);
    }
}
