package dev.hossam.reporthub.datasets.infra;

import dev.hossam.reporthub.datasets.domain.Aggregation;
import dev.hossam.reporthub.datasets.domain.ColumnType;
import dev.hossam.reporthub.datasets.domain.CompareOp;
import dev.hossam.reporthub.datasets.domain.KpiDefinition;
import dev.hossam.reporthub.datasets.domain.Template;
import dev.hossam.reporthub.datasets.domain.TemplateColumn;
import dev.hossam.reporthub.datasets.domain.TemplateDefinition;
import dev.hossam.reporthub.datasets.domain.TemplateRepository;
import dev.hossam.reporthub.datasets.domain.TemplateSummary;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Templates with plain SQL (bound parameters only). An update saves the whole aggregate in the
 * caller's transaction: columns first (so new keys get ids), then KPIs (which point at columns),
 * then removed columns (no KPI points at them any more), then sites. Unique keys are checked at
 * commit (V5, deferrable), so the order of the column updates doesn't matter.
 */
@Repository
class JdbcTemplateRepository implements TemplateRepository {

    private final JdbcClient jdbc;

    JdbcTemplateRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<TemplateSummary> findAllSummaries() {
        return jdbc.sql(
                        """
                        select t.id, t.name_en, t.name_ar, t.locked,
                               (select count(*) from template_column c where c.template_id = t.id)
                                   as column_count,
                               (select count(*) from kpi_definition k where k.template_id = t.id)
                                   as kpi_count,
                               (select coalesce(array_agg(s.site_id order by s.site_id), '{}')
                                  from template_site s where s.template_id = t.id) as site_ids
                        from dataset_template t
                        order by lower(t.name_en), t.id
                        """)
                .query((rs, row) ->
                        new TemplateSummary(
                                rs.getLong("id"),
                                rs.getString("name_en"),
                                rs.getString("name_ar"),
                                rs.getBoolean("locked"),
                                longs(rs.getArray("site_ids")),
                                rs.getInt("column_count"),
                                rs.getInt("kpi_count")))
                .list();
    }

    @Override
    public Optional<Template> findById(long id) {
        return load(id);
    }

    @Override
    public Optional<Template> lockById(long id) {
        boolean exists =
                jdbc.sql("select id from dataset_template where id = :id for update")
                        .param("id", id)
                        .query(Long.class)
                        .optional()
                        .isPresent();
        return exists ? load(id) : Optional.empty();
    }

    @Override
    public boolean nameTaken(String nameEn, String nameAr, Long exceptId) {
        return jdbc.sql(
                        """
                        select exists (select 1 from dataset_template
                                        where (lower(name_en) = lower(:en) or lower(name_ar) = lower(:ar))
                                          and (cast(:except as bigint) is null or id <> :except))
                        """)
                .param("en", nameEn)
                .param("ar", nameAr)
                .param("except", exceptId, Types.BIGINT)
                .query(Boolean.class)
                .single();
    }

    @Override
    public Template insert(TemplateDefinition definition) {
        long id =
                jdbc.sql(
                                "insert into dataset_template (name_en, name_ar) values (:en, :ar)"
                                        + " returning id")
                        .param("en", definition.nameEn())
                        .param("ar", definition.nameAr())
                        .query(Long.class)
                        .single();
        saveChildren(id, definition);
        return load(id).orElseThrow();
    }

    @Override
    public Template update(long id, TemplateDefinition definition) {
        jdbc.sql(
                        "update dataset_template set name_en = :en, name_ar = :ar, updated_at = now()"
                                + " where id = :id")
                .param("en", definition.nameEn())
                .param("ar", definition.nameAr())
                .param("id", id)
                .update();
        saveChildren(id, definition);
        return load(id).orElseThrow();
    }

    @Override
    public void markLocked(long id) {
        jdbc.sql("update dataset_template set locked = true where id = :id and not locked")
                .param("id", id)
                .update();
    }

    @Override
    public Optional<Long> templateOfKpi(long kpiId) {
        return jdbc.sql("select template_id from kpi_definition where id = :k")
                .param("k", kpiId)
                .query(Long.class)
                .optional();
    }

    @Override
    public boolean isAssigned(long templateId, long siteId) {
        return jdbc.sql(
                        "select exists (select 1 from template_site"
                                + " where template_id = :t and site_id = :s)")
                .param("t", templateId)
                .param("s", siteId)
                .query(Boolean.class)
                .single();
    }

    private void saveChildren(long templateId, TemplateDefinition definition) {
        Map<String, Long> columnIdByKey = new HashMap<>();
        Set<Long> keptColumns = new HashSet<>();
        List<TemplateColumn> columns = definition.columns();
        for (int position = 0; position < columns.size(); position++) {
            TemplateColumn column = columns.get(position);
            long columnId = saveColumn(templateId, position, column);
            columnIdByKey.put(column.key(), columnId);
            keptColumns.add(columnId);
        }

        Set<Long> keptKpis = new HashSet<>();
        definition.kpis().stream()
                .map(KpiDefinition::id)
                .filter(java.util.Objects::nonNull)
                .forEach(keptKpis::add);
        deleteChildrenExcept(
                "kpi_definition", templateId, keptKpis); // thresholds go with them (V5)
        for (KpiDefinition kpi : definition.kpis()) {
            saveKpi(templateId, kpi, columnIdByKey.get(kpi.columnKey()));
        }
        deleteChildrenExcept("template_column", templateId, keptColumns);

        jdbc.sql("delete from template_site where template_id = :t")
                .param("t", templateId)
                .update();
        for (Long siteId : definition.siteIds()) {
            jdbc.sql("insert into template_site (template_id, site_id) values (:t, :s)")
                    .param("t", templateId)
                    .param("s", siteId)
                    .update();
        }
    }

    private long saveColumn(long templateId, int position, TemplateColumn column) {
        MapSqlParameterSource params =
                new MapSqlParameterSource()
                        .addValue("t", templateId)
                        .addValue("position", position)
                        .addValue("key", column.key())
                        .addValue("en", column.headerEn())
                        .addValue("ar", column.headerAr())
                        .addValue("type", column.type().name())
                        .addValue("required", column.required())
                        .addValue("unit", column.unit(), Types.VARCHAR)
                        .addValue("min", column.min(), Types.NUMERIC)
                        .addValue("max", column.max(), Types.NUMERIC);
        if (column.id() == null) {
            return jdbc.sql(
                            """
                            insert into template_column (template_id, position, column_key, header_en,
                                header_ar, type, required, unit, min_value, max_value)
                            values (:t, :position, :key, :en, :ar, :type, :required, :unit, :min, :max)
                            returning id
                            """)
                    .paramSource(params)
                    .query(Long.class)
                    .single();
        }
        jdbc.sql(
                        """
                        update template_column set position = :position, column_key = :key,
                            header_en = :en, header_ar = :ar, type = :type, required = :required,
                            unit = :unit, min_value = :min, max_value = :max
                        where id = :id and template_id = :t
                        """)
                .paramSource(params.addValue("id", column.id()))
                .update();
        return column.id();
    }

    private void saveKpi(long templateId, KpiDefinition kpi, Long columnId) {
        MapSqlParameterSource params =
                new MapSqlParameterSource()
                        .addValue("t", templateId)
                        .addValue("column", columnId)
                        .addValue("code", kpi.code())
                        .addValue("en", kpi.nameEn())
                        .addValue("ar", kpi.nameAr())
                        .addValue("aggregation", kpi.aggregation().name())
                        .addValue(
                                "op",
                                kpi.rowLimitOp() == null ? null : kpi.rowLimitOp().name(),
                                Types.VARCHAR)
                        .addValue("limit", kpi.rowLimitValue(), Types.NUMERIC)
                        .addValue("unit", kpi.unit(), Types.VARCHAR);
        if (kpi.id() == null) {
            jdbc.sql(
                            """
                            insert into kpi_definition (template_id, column_id, code, name_en, name_ar,
                                aggregation, row_limit_op, row_limit_value, unit)
                            values (:t, :column, :code, :en, :ar, :aggregation, :op, :limit, :unit)
                            """)
                    .paramSource(params)
                    .update();
            return;
        }
        jdbc.sql(
                        """
                        update kpi_definition set column_id = :column, code = :code, name_en = :en,
                            name_ar = :ar, aggregation = :aggregation, row_limit_op = :op,
                            row_limit_value = :limit, unit = :unit
                        where id = :id and template_id = :t
                        """)
                .paramSource(params.addValue("id", kpi.id()))
                .update();
    }

    /** {@code table} is one of two constants above, never input. */
    private void deleteChildrenExcept(String table, long templateId, Set<Long> keep) {
        if (keep.isEmpty()) {
            jdbc.sql("delete from " + table + " where template_id = :t")
                    .param("t", templateId)
                    .update();
            return;
        }
        jdbc.sql("delete from " + table + " where template_id = :t and id not in (:keep)")
                .param("t", templateId)
                .param("keep", List.copyOf(keep))
                .update();
    }

    private Optional<Template> load(long id) {
        record Header(String nameEn, String nameAr, boolean locked) {}
        Optional<Header> header =
                jdbc.sql("select name_en, name_ar, locked from dataset_template where id = :id")
                        .param("id", id)
                        .query((rs, row) ->
                                new Header(
                                        rs.getString("name_en"),
                                        rs.getString("name_ar"),
                                        rs.getBoolean("locked")))
                        .optional();
        if (header.isEmpty()) {
            return Optional.empty();
        }
        List<TemplateColumn> columns =
                jdbc.sql(
                                """
                                select id, column_key, header_en, header_ar, type, required, unit,
                                       min_value, max_value
                                from template_column where template_id = :id order by position
                                """)
                        .param("id", id)
                        .query(JdbcTemplateRepository::column)
                        .list();
        List<KpiDefinition> kpis =
                jdbc.sql(
                                """
                                select k.id, k.code, k.name_en, k.name_ar, k.aggregation, c.column_key,
                                       k.row_limit_op, k.row_limit_value, k.unit
                                from kpi_definition k join template_column c on c.id = k.column_id
                                where k.template_id = :id order by k.id
                                """)
                        .param("id", id)
                        .query(JdbcTemplateRepository::kpi)
                        .list();
        Set<Long> sites =
                new HashSet<>(
                        jdbc.sql("select site_id from template_site where template_id = :id")
                                .param("id", id)
                                .query(Long.class)
                                .list());
        Header h = header.get();
        return Optional.of(
                new Template(id, h.nameEn(), h.nameAr(), h.locked(), columns, kpis, sites));
    }

    private static TemplateColumn column(ResultSet rs, int row) throws SQLException {
        return new TemplateColumn(
                rs.getLong("id"),
                rs.getString("column_key"),
                rs.getString("header_en"),
                rs.getString("header_ar"),
                ColumnType.valueOf(rs.getString("type")),
                rs.getBoolean("required"),
                rs.getString("unit"),
                rs.getBigDecimal("min_value"),
                rs.getBigDecimal("max_value"));
    }

    private static KpiDefinition kpi(ResultSet rs, int row) throws SQLException {
        String op = rs.getString("row_limit_op");
        return new KpiDefinition(
                rs.getLong("id"),
                rs.getString("code"),
                rs.getString("name_en"),
                rs.getString("name_ar"),
                Aggregation.valueOf(rs.getString("aggregation")),
                rs.getString("column_key"),
                op == null ? null : CompareOp.valueOf(op),
                rs.getBigDecimal("row_limit_value"),
                rs.getString("unit"));
    }

    private static Set<Long> longs(Array array) throws SQLException {
        Set<Long> result = new HashSet<>();
        for (Object value : (Object[]) array.getArray()) {
            result.add(((Number) value).longValue());
        }
        return result;
    }
}
