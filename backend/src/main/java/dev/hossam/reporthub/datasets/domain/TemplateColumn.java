package dev.hossam.reporthub.datasets.domain;

import java.math.BigDecimal;
import org.springframework.modulith.NamedInterface;

/**
 * One column of a template (contract {@code TemplateColumn}).
 *
 * @param id null for a column that isn't saved yet
 * @param key stable JSONB key of the stored rows (ADR-004); headers may be relabelled freely
 * @param min only for NUMBER columns; checked per cell on upload (F4)
 */
@NamedInterface("model")
public record TemplateColumn(
        Long id,
        String key,
        String headerEn,
        String headerAr,
        ColumnType type,
        boolean required,
        String unit,
        BigDecimal min,
        BigDecimal max) {}
