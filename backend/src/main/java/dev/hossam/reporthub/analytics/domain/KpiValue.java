package dev.hossam.reporthub.analytics.domain;

import java.time.YearMonth;

/** A KPI value to store for the active upload of one site and month (V7 {@code kpi_value}). */
public record KpiValue(
        long uploadId,
        long kpiId,
        long siteId,
        YearMonth month,
        KpiResult result,
        Severity severity) {}
