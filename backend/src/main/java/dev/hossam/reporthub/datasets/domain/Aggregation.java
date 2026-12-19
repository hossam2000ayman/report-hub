package dev.hossam.reporthub.datasets.domain;

/** How a KPI is computed over one column (contract {@code Aggregation}, US-04). */
public enum Aggregation {
    AVG,
    MIN,
    MAX,
    SUM,
    /** Rows with a value in the column; works on any column type. */
    COUNT,
    /** Percentage of valued rows outside the KPI's row limit, e.g. temperature > 30. */
    PCT_OUTSIDE;

    /** Every aggregation except COUNT needs a NUMBER column. */
    public boolean needsNumberColumn() {
        return this != COUNT;
    }
}
