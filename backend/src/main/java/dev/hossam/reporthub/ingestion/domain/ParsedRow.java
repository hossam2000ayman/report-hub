package dev.hossam.reporthub.ingestion.domain;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A valid data row, ready to store (ADR-004).
 *
 * @param rowNo the file's row number
 * @param values by template column key, in template order: {@link java.math.BigDecimal} for NUMBER,
 *     {@link java.time.LocalDate} for DATE, {@link String} for TEXT; empty cells left out
 */
public record ParsedRow(int rowNo, Map<String, Object> values) {

    public ParsedRow {
        values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
    }
}
