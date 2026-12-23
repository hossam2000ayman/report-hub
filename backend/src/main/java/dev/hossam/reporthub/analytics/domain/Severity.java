package dev.hossam.reporthub.analytics.domain;

import java.math.BigDecimal;
import org.springframework.modulith.NamedInterface;

/** BR-06: how bad one KPI value is. A value that is not OK is an alert. */
@NamedInterface("model")
public enum Severity {
    OK,
    WARNING,
    CRITICAL;

    /**
     * Spec F4 D-8. No threshold → OK. {@code ABOVE}: value ≥ critical → CRITICAL, ≥ warning →
     * WARNING; {@code BELOW} mirrored. Bounds are inclusive: "30 or more" is how people read a
     * limit.
     */
    public static Severity of(BigDecimal value, Threshold threshold) {
        if (threshold == null) {
            return OK;
        }
        return switch (threshold.direction()) {
            case ABOVE -> {
                if (value.compareTo(threshold.critical()) >= 0) {
                    yield CRITICAL;
                }
                yield value.compareTo(threshold.warning()) >= 0 ? WARNING : OK;
            }
            case BELOW -> {
                if (value.compareTo(threshold.critical()) <= 0) {
                    yield CRITICAL;
                }
                yield value.compareTo(threshold.warning()) <= 0 ? WARNING : OK;
            }
        };
    }
}
