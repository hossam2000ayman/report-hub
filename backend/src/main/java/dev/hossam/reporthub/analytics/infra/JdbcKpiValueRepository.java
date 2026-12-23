package dev.hossam.reporthub.analytics.infra;

import dev.hossam.reporthub.analytics.domain.KpiValue;
import dev.hossam.reporthub.analytics.domain.KpiValueRepository;
import dev.hossam.reporthub.analytics.domain.Threshold;
import java.sql.Date;
import java.time.YearMonth;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** {@code kpi_value} (V7) and {@code kpi_threshold} (V5; owned by analytics, spec F7 D-3). */
@Repository
class JdbcKpiValueRepository implements KpiValueRepository {

    private final JdbcClient jdbc;
    private final JdbcTemplate batch;

    JdbcKpiValueRepository(JdbcClient jdbc, JdbcTemplate batch) {
        this.jdbc = jdbc;
        this.batch = batch;
    }

    @Override
    public void delete(long siteId, YearMonth month, Collection<Long> kpiIds) {
        if (kpiIds.isEmpty()) {
            return;
        }
        jdbc.sql("delete from kpi_value where site_id = ? and period_month = ? and kpi_id = any(?)")
                .params(siteId, Date.valueOf(month.atDay(1)), kpiIds.toArray(Long[]::new))
                .update();
    }

    @Override
    public void insert(List<KpiValue> values) {
        if (values.isEmpty()) {
            return;
        }
        batch.batchUpdate(
                "insert into kpi_value (upload_id, kpi_id, site_id, period_month, value, part_a, part_b, severity)"
                        + " values (?, ?, ?, ?, ?, ?, ?, ?)",
                values,
                values.size(),
                (ps, v) -> {
                    ps.setLong(1, v.uploadId());
                    ps.setLong(2, v.kpiId());
                    ps.setLong(3, v.siteId());
                    ps.setDate(4, Date.valueOf(v.month().atDay(1)));
                    ps.setBigDecimal(5, v.result().value());
                    ps.setBigDecimal(6, v.result().partA());
                    ps.setBigDecimal(7, v.result().partB());
                    ps.setString(8, v.severity().name());
                });
    }

    @Override
    public Map<Long, Threshold> thresholds(Collection<Long> kpiIds) {
        Map<Long, Threshold> thresholds = new HashMap<>();
        if (kpiIds.isEmpty()) {
            return thresholds;
        }
        jdbc.sql(
                        "select kpi_id, direction, warning_value, critical_value from kpi_threshold"
                                + " where kpi_id = any(?)")
                .param(kpiIds.toArray(Long[]::new))
                .query((rs, n) -> {
                    thresholds.put(
                            rs.getLong("kpi_id"),
                            new Threshold(
                                    Threshold.Direction.valueOf(rs.getString("direction")),
                                    rs.getBigDecimal("warning_value"),
                                    rs.getBigDecimal("critical_value")));
                    return null;
                })
                .list();
        return thresholds;
    }
}
