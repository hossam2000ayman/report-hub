package dev.hossam.reporthub.analytics.domain;

import static org.assertj.core.api.Assertions.assertThat;

import dev.hossam.reporthub.datasets.domain.Aggregation;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Spec F5 D-1: monthly values roll up exactly across sites and months. */
class KpiRollupTest {

    private static KpiResult avg(String sum, String count) {
        BigDecimal s = new BigDecimal(sum);
        BigDecimal n = new BigDecimal(count);
        return new KpiResult(s.divide(n, 4, java.math.RoundingMode.HALF_UP), s, n);
    }

    private static KpiResult single(String value) {
        return new KpiResult(new BigDecimal(value), new BigDecimal(value), null);
    }

    @Test
    void US09_avgRollupIsWeightedByCount() {
        // WH-01: 3,000 readings averaging 20.0; WH-02: 1,000 readings averaging 30.0
        List<KpiResult> months = List.of(avg("60000", "3000"), avg("30000", "1000"));

        assertThat(KpiRollup.combine(Aggregation.AVG, months))
                .hasValueSatisfying(v -> assertThat(v).isEqualByComparingTo("22.5"));
    }

    @Test
    void US09_pctOutsideRollupUsesCounts() {
        // 300 of 3,000 outside (10 %) and 500 of 1,000 outside (50 %): 800 of 4,000 = 20 %, not 30
        // %
        List<KpiResult> months =
                List.of(
                        new KpiResult(
                                new BigDecimal("10"),
                                new BigDecimal("300"),
                                new BigDecimal("3000")),
                        new KpiResult(
                                new BigDecimal("50"),
                                new BigDecimal("500"),
                                new BigDecimal("1000")));

        assertThat(KpiRollup.combine(Aggregation.PCT_OUTSIDE, months))
                .hasValueSatisfying(v -> assertThat(v).isEqualByComparingTo("20"));
    }

    @Test
    void US09_minMaxSumCountRollups() {
        List<KpiResult> months = List.of(single("12.5"), single("-3"), single("40"));

        assertThat(KpiRollup.combine(Aggregation.MIN, months).orElseThrow())
                .isEqualByComparingTo("-3");
        assertThat(KpiRollup.combine(Aggregation.MAX, months).orElseThrow())
                .isEqualByComparingTo("40");
        assertThat(KpiRollup.combine(Aggregation.SUM, months).orElseThrow())
                .isEqualByComparingTo("49.5");
        assertThat(KpiRollup.combine(Aggregation.COUNT, List.of(single("30"), single("31"))))
                .hasValueSatisfying(v -> assertThat(v).isEqualByComparingTo("61"));
    }

    @Test
    void US09_resultHasTheStoredScale() {
        // 10 / 3 = 3.3333 (scale 4, HALF_UP), like a single month's value (spec F4 §6)
        assertThat(KpiRollup.combine(Aggregation.AVG, List.of(avg("10", "3"))).orElseThrow())
                .isEqualTo(new BigDecimal("3.3333"));
    }

    @Test
    void US09_noPartsMeansNoValue() {
        assertThat(KpiRollup.combine(Aggregation.AVG, List.of())).isEmpty();
        assertThat(KpiRollup.value(Aggregation.SUM, null)).isEmpty();
    }

    @Test
    void US09_totalsAddUpLikeSqlSumMinMax() {
        KpiTotals a = KpiTotals.of(List.of(avg("60000", "3000")));
        KpiTotals b = KpiTotals.of(List.of(avg("30000", "1000")));

        KpiTotals both = a.plus(b);

        assertThat(both.sumA()).isEqualByComparingTo("90000");
        assertThat(both.sumB()).isEqualByComparingTo("4000");
        assertThat(both.minA()).isEqualByComparingTo("30000");
        assertThat(both.maxA()).isEqualByComparingTo("60000");
    }

    @Test
    void BR06_cardSeverityOnRolledUpValue() {
        // the months alone are 25.0 (WARNING) and 27.2 (WARNING); the card judges the roll-up
        Threshold above = new Threshold(Threshold.Direction.ABOVE, bd("25"), bd("30"));
        BigDecimal rolled =
                KpiRollup.combine(
                                Aggregation.AVG,
                                List.of(avg("75000", "3000"), avg("27200", "1000")))
                        .orElseThrow();

        assertThat(rolled).isEqualByComparingTo("25.55");
        assertThat(Severity.of(rolled, above)).isEqualTo(Severity.WARNING);
        assertThat(Severity.of(bd("26.1"), above)).isEqualTo(Severity.WARNING);
        assertThat(Severity.of(bd("24.99"), above)).isEqualTo(Severity.OK);
    }

    private static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }
}
