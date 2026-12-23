package dev.hossam.reporthub.analytics.application;

import dev.hossam.reporthub.analytics.domain.Severity;
import java.math.BigDecimal;
import java.time.YearMonth;

/** A KPI value that isn't OK (contract {@code Alert}, BR-06). */
public record KpiAlert(
        long kpiId,
        String kpiCode,
        long siteId,
        YearMonth month,
        BigDecimal value,
        Severity severity) {}
