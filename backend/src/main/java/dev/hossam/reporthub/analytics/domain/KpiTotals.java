package dev.hossam.reporthub.analytics.domain;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.Objects;

/**
 * Sums, minimum and maximum of the stored parts of a group of KPI values (spec F5 D-1). These are
 * the only things SQL needs to add up: {@code sum}, {@code min} and {@code max} combine in any
 * order, so the dashboard can group by KPI, month or site in one query and stay exact.
 *
 * @param sumB null when the aggregation stores no second part (SUM, COUNT, MIN, MAX)
 */
public record KpiTotals(BigDecimal sumA, BigDecimal sumB, BigDecimal minA, BigDecimal maxA) {

    public KpiTotals {
        Objects.requireNonNull(sumA, "sumA");
        Objects.requireNonNull(minA, "minA");
        Objects.requireNonNull(maxA, "maxA");
    }

    /**
     * @return null for an empty collection (no value at all)
     */
    public static KpiTotals of(Collection<KpiResult> results) {
        KpiTotals totals = null;
        for (KpiResult r : results) {
            KpiTotals one = new KpiTotals(r.partA(), r.partB(), r.partA(), r.partA());
            totals = totals == null ? one : totals.plus(one);
        }
        return totals;
    }

    public KpiTotals plus(KpiTotals other) {
        return new KpiTotals(
                sumA.add(other.sumA),
                sumB == null ? other.sumB : other.sumB == null ? sumB : sumB.add(other.sumB),
                minA.min(other.minA),
                maxA.max(other.maxA));
    }
}
