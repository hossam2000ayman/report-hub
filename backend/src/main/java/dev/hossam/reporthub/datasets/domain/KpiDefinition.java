package dev.hossam.reporthub.datasets.domain;

import java.math.BigDecimal;
import org.springframework.modulith.NamedInterface;

/**
 * A KPI computed for every upload of a template (contract {@code KpiDefinition}, US-04).
 *
 * @param id null for a KPI that isn't saved yet
 * @param columnKey the template column it is computed over
 * @param rowLimitOp with {@code rowLimitValue}: only for PCT_OUTSIDE, e.g. GT 30
 */
@NamedInterface("model")
public record KpiDefinition(
        Long id,
        String code,
        String nameEn,
        String nameAr,
        Aggregation aggregation,
        String columnKey,
        CompareOp rowLimitOp,
        BigDecimal rowLimitValue,
        String unit) {}
