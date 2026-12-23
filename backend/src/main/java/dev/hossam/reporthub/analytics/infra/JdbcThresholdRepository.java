package dev.hossam.reporthub.analytics.infra;

import dev.hossam.reporthub.analytics.domain.Threshold;
import dev.hossam.reporthub.analytics.domain.ThresholdRepository;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** {@code kpi_threshold} (V5) and the severity column of {@code kpi_value} (V7). */
@Repository
class JdbcThresholdRepository implements ThresholdRepository {

    /**
     * BR-06 in SQL, the same inclusive rule as {@code Severity.of}: one {@code UPDATE … CASE} for
     * every stored month instead of a loop, and the counts come back in the same statement.
     */
    private static final String REMARK =
            """
            with changed as (
                update kpi_value set severity = case
                    when :direction = 'ABOVE' and value >= :critical then 'CRITICAL'
                    when :direction = 'ABOVE' and value >= :warning then 'WARNING'
                    when :direction = 'BELOW' and value <= :critical then 'CRITICAL'
                    when :direction = 'BELOW' and value <= :warning then 'WARNING'
                    else 'OK' end
                where kpi_id = :kpi
                returning severity)
            select count(*) filter (where severity = 'WARNING') as warning,
                   count(*) filter (where severity = 'CRITICAL') as critical
            from changed
            """;

    private final JdbcClient jdbc;

    JdbcThresholdRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Threshold> find(long kpiId) {
        return jdbc.sql(
                        "select direction, warning_value, critical_value from kpi_threshold where kpi_id = ?")
                .param(kpiId)
                .query((rs, n) ->
                        new Threshold(
                                Threshold.Direction.valueOf(rs.getString("direction")),
                                rs.getBigDecimal("warning_value"),
                                rs.getBigDecimal("critical_value")))
                .optional();
    }

    @Override
    public void save(long kpiId, Threshold t) {
        jdbc.sql(
                        "insert into kpi_threshold (kpi_id, direction, warning_value, critical_value)"
                                + " values (?, ?, ?, ?) on conflict (kpi_id) do update set"
                                + " direction = excluded.direction, warning_value = excluded.warning_value,"
                                + " critical_value = excluded.critical_value")
                .params(kpiId, t.direction().name(), t.warning(), t.critical())
                .update();
    }

    @Override
    public boolean delete(long kpiId) {
        return jdbc.sql("delete from kpi_threshold where kpi_id = ?").param(kpiId).update() > 0;
    }

    @Override
    public Counts remark(long kpiId, Threshold t) {
        if (t == null) {
            jdbc.sql("update kpi_value set severity = 'OK' where kpi_id = ? and severity <> 'OK'")
                    .param(kpiId)
                    .update();
            return new Counts(0, 0);
        }
        return jdbc.sql(REMARK)
                .param("direction", t.direction().name())
                .param("warning", t.warning())
                .param("critical", t.critical())
                .param("kpi", kpiId)
                .query((rs, n) -> new Counts(rs.getLong("warning"), rs.getLong("critical")))
                .single();
    }

    @Override
    public Counts counts(long kpiId) {
        return jdbc.sql(
                        "select count(*) filter (where severity = 'WARNING') as warning,"
                                + " count(*) filter (where severity = 'CRITICAL') as critical"
                                + " from kpi_value where kpi_id = ?")
                .param(kpiId)
                .query((rs, n) -> new Counts(rs.getLong("warning"), rs.getLong("critical")))
                .single();
    }
}
