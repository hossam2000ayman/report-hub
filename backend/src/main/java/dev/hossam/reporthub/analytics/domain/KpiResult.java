package dev.hossam.reporthub.analytics.domain;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * One KPI of one upload.
 *
 * @param value shown to users, scale 4 ({@code HALF_UP}, spec F4 §6); PCT_OUTSIDE is 0–100
 * @param partA with {@code partB}, the parts that roll up exactly across sites and months (spec F5
 *     D-1): AVG sum / count, PCT_OUTSIDE outside / valued; SUM, COUNT, MIN, MAX the value / null
 */
public record KpiResult(BigDecimal value, BigDecimal partA, BigDecimal partB) {

    public KpiResult {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(partA, "partA");
    }
}
