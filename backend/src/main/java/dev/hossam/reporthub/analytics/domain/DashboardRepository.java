package dev.hossam.reporthub.analytics.domain;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.Collection;
import java.util.List;

/**
 * Read side of {@code kpi_value} for the dashboard (F5) and the report (F6). Every method takes the
 * sites to include: BR-05 is part of each query, never applied afterwards.
 */
public interface DashboardRepository {

    /** Which grouping a {@link Group} is: the whole period, one month, or one site. */
    enum Level {
        KPI,
        KPI_MONTH,
        KPI_SITE
    }

    /**
     * Stored parts added up for one KPI over the chosen sites and months.
     *
     * @param month set for {@link Level#KPI_MONTH} only
     * @param siteId set for {@link Level#KPI_SITE} only
     */
    record Group(Level level, long kpiId, YearMonth month, Long siteId, KpiTotals totals) {}

    /** A stored value that isn't OK (BR-06). */
    record StoredAlert(
            long kpiId, long siteId, YearMonth month, BigDecimal value, Severity severity) {}

    /** The first {@code limit} alerts and how many there are in all. */
    record Alerts(List<StoredAlert> items, long total) {}

    /** All three groupings in one pass over the stored values. */
    List<Group> totals(Collection<Long> kpiIds, Collection<Long> siteIds, Period period);

    /** Spec F6 BR-06: CRITICAL first, then newest month, then site and KPI (the PDF table). */
    Alerts outliers(Collection<Long> kpiIds, Collection<Long> siteIds, Period period, int limit);

    /** Newest month first, then CRITICAL before WARNING, then site and KPI (stable order). */
    Alerts alerts(Collection<Long> kpiIds, Collection<Long> siteIds, Period period, int limit);
}
