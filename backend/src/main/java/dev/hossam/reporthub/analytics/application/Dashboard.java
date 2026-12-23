package dev.hossam.reporthub.analytics.application;

import dev.hossam.reporthub.analytics.domain.Period;
import dev.hossam.reporthub.analytics.domain.Severity;
import dev.hossam.reporthub.analytics.domain.Threshold;
import dev.hossam.reporthub.datasets.domain.KpiDefinition;
import dev.hossam.reporthub.datasets.domain.Template;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;

/**
 * Everything the dashboard shows (US-09…US-11, US-14) for one template, period and set of sites.
 * The PDF report (F6) renders this same object, so the two can never disagree (spec F6 D-1).
 *
 * @param siteIds the effective sites: requested ∩ visible (BR-05), sorted
 * @param alerts the newest {@link DashboardService#MAX_ALERTS}; {@code totalAlerts} counts all
 * @param missing null when the period has no complete month (BR-13)
 */
public record Dashboard(
        Template template,
        Period period,
        List<Long> siteIds,
        List<Card> kpis,
        List<Point> trend,
        List<Bar> bySite,
        List<KpiAlert> alerts,
        long totalAlerts,
        Missing missing) {

    /**
     * @param value null = no data for this KPI in the period
     * @param threshold null = no limits (severity is then OK)
     */
    public record Card(
            KpiDefinition kpi, BigDecimal value, Severity severity, Threshold threshold) {}

    /** One month of one KPI over the chosen sites (months without data have no point). */
    public record Point(long kpiId, YearMonth month, BigDecimal value, Severity severity) {}

    /** One site's value of one KPI over the whole period. */
    public record Bar(long kpiId, long siteId, BigDecimal value, Severity severity) {}

    /** Active assigned sites with no active upload for {@code month} (BR-13), sorted. */
    public record Missing(YearMonth month, List<Long> siteIds) {}
}
