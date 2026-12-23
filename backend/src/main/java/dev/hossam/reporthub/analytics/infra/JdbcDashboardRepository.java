package dev.hossam.reporthub.analytics.infra;

import dev.hossam.reporthub.analytics.domain.DashboardRepository;
import dev.hossam.reporthub.analytics.domain.KpiTotals;
import dev.hossam.reporthub.analytics.domain.Period;
import dev.hossam.reporthub.analytics.domain.Severity;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Dashboard queries on {@code kpi_value} only (spec F5 NFR-01: ≈ 1,560 rows for the full demo, read
 * through {@code ix_kpi_value_kpi_month} and the partial alerts index of V7).
 */
@Repository
class JdbcDashboardRepository implements DashboardRepository {

    /**
     * {@code GROUPING SETS} computes the three groupings in one scan. {@code grouping(month, site)}
     * is a bit mask of the columns rolled away: 3 = both (per KPI), 1 = site (per month), 2 = month
     * (per site).
     */
    static final String TOTALS = // package-private: the performance test explains it
            """
            select kpi_id, period_month, site_id, grouping(period_month, site_id) as level,
                   sum(part_a) as sum_a, sum(part_b) as sum_b, min(part_a) as min_a, max(part_a) as max_a
            from kpi_value
            where kpi_id = any(?) and site_id = any(?) and period_month between ? and ?
            group by grouping sets ((kpi_id), (kpi_id, period_month), (kpi_id, site_id))
            """;

    /**
     * {@code count(*) over ()} is computed before {@code limit}: the total comes in the same query.
     */
    static final String ALERTS =
            """
            select kpi_id, site_id, period_month, value, severity, count(*) over () as total
            from kpi_value
            where severity <> 'OK' and kpi_id = any(?) and site_id = any(?)
              and period_month between ? and ?
            order by period_month desc, case severity when 'CRITICAL' then 0 else 1 end, site_id, kpi_id
            limit ?
            """;

    static final String OUTLIERS =
            ALERTS.replace(
                    "order by period_month desc, case severity when 'CRITICAL' then 0 else 1 end,",
                    "order by case severity when 'CRITICAL' then 0 else 1 end, period_month desc,");

    private final JdbcClient jdbc;

    JdbcDashboardRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<Group> totals(Collection<Long> kpiIds, Collection<Long> siteIds, Period period) {
        if (kpiIds.isEmpty() || siteIds.isEmpty()) {
            return List.of();
        }
        return jdbc.sql(TOTALS)
                .params(
                        kpiIds.toArray(Long[]::new),
                        siteIds.toArray(Long[]::new),
                        first(period.from()),
                        first(period.to()))
                .query((rs, n) -> group(rs))
                .list();
    }

    @Override
    public Alerts alerts(
            Collection<Long> kpiIds, Collection<Long> siteIds, Period period, int limit) {
        return alerts(ALERTS, kpiIds, siteIds, period, limit);
    }

    @Override
    public Alerts outliers(
            Collection<Long> kpiIds, Collection<Long> siteIds, Period period, int limit) {
        return alerts(OUTLIERS, kpiIds, siteIds, period, limit);
    }

    private Alerts alerts(
            String sql,
            Collection<Long> kpiIds,
            Collection<Long> siteIds,
            Period period,
            int limit) {
        if (kpiIds.isEmpty() || siteIds.isEmpty()) {
            return new Alerts(List.of(), 0);
        }
        long[] total = {0};
        List<StoredAlert> items = new ArrayList<>();
        jdbc.sql(sql)
                .params(
                        kpiIds.toArray(Long[]::new),
                        siteIds.toArray(Long[]::new),
                        first(period.from()),
                        first(period.to()),
                        limit)
                .query(rs -> {
                    total[0] = rs.getLong("total");
                    items.add(
                            new StoredAlert(
                                    rs.getLong("kpi_id"),
                                    rs.getLong("site_id"),
                                    month(rs),
                                    rs.getBigDecimal("value"),
                                    Severity.valueOf(rs.getString("severity"))));
                });
        return new Alerts(items, total[0]);
    }

    private static Group group(ResultSet rs) throws SQLException {
        Level level =
                switch (rs.getInt("level")) {
                    case 3 -> Level.KPI;
                    case 1 -> Level.KPI_MONTH;
                    case 2 -> Level.KPI_SITE;
                    default -> throw new IllegalStateException("grouping " + rs.getInt("level"));
                };
        KpiTotals totals =
                new KpiTotals(
                        rs.getBigDecimal("sum_a"),
                        rs.getBigDecimal("sum_b"),
                        rs.getBigDecimal("min_a"),
                        rs.getBigDecimal("max_a"));
        return new Group(
                level,
                rs.getLong("kpi_id"),
                level == Level.KPI_MONTH ? month(rs) : null,
                level == Level.KPI_SITE ? rs.getLong("site_id") : null,
                totals);
    }

    private static YearMonth month(ResultSet rs) throws SQLException {
        return YearMonth.from(rs.getDate("period_month").toLocalDate());
    }

    private static Date first(YearMonth month) {
        return Date.valueOf(month.atDay(1));
    }
}
