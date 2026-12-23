package dev.hossam.reporthub.analytics.domain;

import java.math.BigDecimal;
import java.util.Objects;
import org.springframework.modulith.NamedInterface;

/** A KPI's alert limits (US-13; managed in F7, stored in {@code kpi_threshold}). */
@NamedInterface("model")
public record Threshold(Direction direction, BigDecimal warning, BigDecimal critical) {

    /** Which side of the limits is bad. */
    public enum Direction {
        ABOVE,
        BELOW
    }

    public Threshold {
        Objects.requireNonNull(direction, "direction");
        Objects.requireNonNull(warning, "warning");
        Objects.requireNonNull(critical, "critical");
    }
}
