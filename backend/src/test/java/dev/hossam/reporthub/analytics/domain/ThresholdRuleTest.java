package dev.hossam.reporthub.analytics.domain;

import static org.assertj.core.api.Assertions.assertThat;

import dev.hossam.reporthub.analytics.domain.ThresholdRule.Violation;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** US-13 / spec F7 D-2: limits must be in the order the direction needs. */
class ThresholdRuleTest {

    private static BigDecimal bd(String v) {
        return new BigDecimal(v);
    }

    @Test
    void US13_aboveNeedsWarningBelowCritical() {
        assertThat(ThresholdRule.check("ABOVE", bd("30"), bd("35"))).isEmpty();
        assertThat(ThresholdRule.check("ABOVE", bd("35"), bd("30")))
                .containsExactly(new Violation("criticalValue", "WRONG_ORDER"));
    }

    @Test
    void US13_belowNeedsWarningAboveCritical() {
        assertThat(ThresholdRule.check("BELOW", bd("40"), bd("30"))).isEmpty();
        assertThat(ThresholdRule.check("BELOW", bd("30"), bd("40")))
                .containsExactly(new Violation("criticalValue", "WRONG_ORDER"));
    }

    @Test
    void US13_equalValuesRejected() {
        assertThat(ThresholdRule.check("ABOVE", bd("30"), bd("30.0")))
                .containsExactly(new Violation("criticalValue", "WRONG_ORDER"));
    }

    @Test
    void US13_requiredAndInvalid() {
        assertThat(ThresholdRule.check(null, null, bd("1")))
                .containsExactly(
                        new Violation("direction", "REQUIRED"),
                        new Violation("warningValue", "REQUIRED"));
        assertThat(ThresholdRule.check("SIDEWAYS", bd("1"), bd("2")))
                .containsExactly(new Violation("direction", "INVALID"));
        // bounded like uploaded numbers: at most 15 integer digits
        assertThat(ThresholdRule.check("ABOVE", bd("1"), bd("1e16")))
                .containsExactly(new Violation("criticalValue", "INVALID"));
    }

    @Test
    void US13_parseGivesTheThreshold() {
        Threshold t = ThresholdRule.parse("BELOW", bd("40"), bd("30"));

        assertThat(t.direction()).isEqualTo(Threshold.Direction.BELOW);
        assertThat(t.warning()).isEqualByComparingTo("40");
    }

    @Test
    void BR06_aboveBoundariesInclusive() {
        Threshold above = ThresholdRule.parse("ABOVE", bd("30"), bd("35"));

        assertThat(Severity.of(bd("29.9"), above)).isEqualTo(Severity.OK);
        assertThat(Severity.of(bd("30.0"), above)).isEqualTo(Severity.WARNING);
        assertThat(Severity.of(bd("34.9"), above)).isEqualTo(Severity.WARNING);
        assertThat(Severity.of(bd("35.0"), above)).isEqualTo(Severity.CRITICAL);
    }

    @Test
    void BR06_belowBoundariesInclusive() {
        Threshold below = ThresholdRule.parse("BELOW", bd("40"), bd("30"));

        assertThat(Severity.of(bd("41"), below)).isEqualTo(Severity.OK);
        assertThat(Severity.of(bd("40"), below)).isEqualTo(Severity.WARNING);
        assertThat(Severity.of(bd("30"), below)).isEqualTo(Severity.CRITICAL);
    }
}
