package dev.hossam.reporthub.analytics.domain;

import static org.assertj.core.api.Assertions.assertThat;

import dev.hossam.reporthub.analytics.domain.Threshold.Direction;
import dev.hossam.reporthub.datasets.domain.Aggregation;
import dev.hossam.reporthub.datasets.domain.CompareOp;
import dev.hossam.reporthub.datasets.domain.KpiDefinition;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** US-04 / US-09 KPI math and BR-06 severity (spec F4 D-8, F5 D-1 roll-up parts). */
class KpiMathTest {

    private static final List<String> TEMPS = Arrays.asList("20", null, "31", "", "35.5", "30");

    private static KpiDefinition kpi(Aggregation aggregation, CompareOp op, String limit) {
        return new KpiDefinition(
                1L,
                "k",
                "K",
                "ك",
                aggregation,
                "temperature_c",
                op,
                limit == null ? null : new BigDecimal(limit),
                null);
    }

    private static KpiResult run(KpiDefinition kpi, List<String> cells) {
        KpiAccumulator accumulator = new KpiAccumulator(kpi);
        cells.forEach(accumulator::add);
        return accumulator.result().orElseThrow();
    }

    private static BigDecimal d(String s) {
        return new BigDecimal(s);
    }

    @Test
    void US09_avgMinMaxSumCountIgnoreEmpty() {
        KpiResult avg = run(kpi(Aggregation.AVG, null, null), TEMPS);
        assertThat(avg.value()).isEqualTo(d("29.1250")); // 116.5 / 4, empty cells don't count
        assertThat(avg.partA()).isEqualByComparingTo("116.5");
        assertThat(avg.partB()).isEqualByComparingTo("4");

        assertThat(run(kpi(Aggregation.MIN, null, null), TEMPS).value()).isEqualTo(d("20.0000"));
        assertThat(run(kpi(Aggregation.MAX, null, null), TEMPS).value()).isEqualTo(d("35.5000"));
        KpiResult sum = run(kpi(Aggregation.SUM, null, null), TEMPS);
        assertThat(sum.value()).isEqualTo(d("116.5000"));
        assertThat(sum.partB()).isNull();
        assertThat(run(kpi(Aggregation.COUNT, null, null), TEMPS).value()).isEqualTo(d("4.0000"));
    }

    @Test
    void US04_pctOutsideUsesRowLimitAndValuedRowsOnly() {
        KpiResult gt30 = run(kpi(Aggregation.PCT_OUTSIDE, CompareOp.GT, "30"), TEMPS);
        assertThat(gt30.value())
                .isEqualTo(d("50.0000")); // 31 and 35.5 of 4 valued rows; 30 isn't > 30
        assertThat(gt30.partA()).isEqualByComparingTo("2");
        assertThat(gt30.partB()).isEqualByComparingTo("4");

        assertThat(run(kpi(Aggregation.PCT_OUTSIDE, CompareOp.GTE, "30"), TEMPS).value())
                .isEqualTo(d("75.0000"));
        assertThat(run(kpi(Aggregation.PCT_OUTSIDE, CompareOp.LT, "30"), TEMPS).value())
                .isEqualTo(d("25.0000"));
        assertThat(run(kpi(Aggregation.PCT_OUTSIDE, CompareOp.LTE, "30"), TEMPS).value())
                .isEqualTo(d("50.0000"));
        // 1 of 3 = 33.3333 (half-up at scale 4)
        assertThat(
                        run(
                                        kpi(Aggregation.PCT_OUTSIDE, CompareOp.GT, "30"),
                                        List.of("31", "1", "2"))
                                .value())
                .isEqualTo(d("33.3333"));
    }

    @Test
    void US09_noValuesMeansNoKpi() {
        for (Aggregation aggregation : Aggregation.values()) {
            KpiAccumulator accumulator =
                    new KpiAccumulator(
                            aggregation == Aggregation.PCT_OUTSIDE
                                    ? kpi(aggregation, CompareOp.GT, "1")
                                    : kpi(aggregation, null, null));
            Arrays.asList(null, "", null).forEach(accumulator::add);
            assertThat(accumulator.result()).as(aggregation.name()).isEmpty();
        }
    }

    @Test
    void US09_countWorksOnTextAndDates() {
        assertThat(
                        run(
                                        kpi(Aggregation.COUNT, null, null),
                                        Arrays.asList("2026-10-01", "Cairo", null))
                                .value())
                .isEqualTo(d("2.0000"));
    }

    @Test
    void BR06_noThresholdIsOk() {
        assertThat(Severity.of(d("1000"), null)).isEqualTo(Severity.OK);
    }

    @ParameterizedTest
    @CsvSource({"24.99, OK", "25, WARNING", "27.9, WARNING", "28, CRITICAL", "99, CRITICAL"})
    void BR06_severityAboveAndBelow(String value, Severity expected) {
        Threshold above = new Threshold(Direction.ABOVE, d("25"), d("28"));
        assertThat(Severity.of(d(value), above)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({"40.01, OK", "40, WARNING", "30.5, WARNING", "30, CRITICAL", "-5, CRITICAL"})
    void BR06_boundaryValuesAreInclusive(String value, Severity expected) {
        Threshold below = new Threshold(Direction.BELOW, d("40"), d("30")); // e.g. humidity too low
        assertThat(Severity.of(d(value), below)).isEqualTo(expected);
    }
}
