package dev.hossam.reporthub.analytics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.hossam.reporthub.TestDatabase;
import dev.hossam.reporthub.TestcontainersConfiguration;
import dev.hossam.reporthub.analytics.application.KpiAlert;
import dev.hossam.reporthub.analytics.application.KpiService;
import dev.hossam.reporthub.analytics.application.UploadRef;
import dev.hossam.reporthub.analytics.domain.Severity;
import dev.hossam.reporthub.datasets.application.TemplateAdminService;
import dev.hossam.reporthub.datasets.application.TemplateAdminService.TemplateInput;
import dev.hossam.reporthub.datasets.domain.Aggregation;
import dev.hossam.reporthub.datasets.domain.ColumnType;
import dev.hossam.reporthub.datasets.domain.KpiDefinition;
import dev.hossam.reporthub.datasets.domain.Template;
import dev.hossam.reporthub.datasets.domain.TemplateColumn;
import dev.hossam.reporthub.datasets.domain.TemplateFixtures;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/** BR-04, BR-06, spec F3 D-2 and the V6 / V7 rules, on real PostgreSQL. */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class KpiServiceTests {

    private static final YearMonth OCT = YearMonth.of(2026, 10);
    private static final YearMonth NOV = YearMonth.of(2026, 11);

    @Autowired JdbcClient jdbc;
    @Autowired JsonMapper json;
    @Autowired TransactionTemplate tx;
    @Autowired KpiService kpis;
    @Autowired TemplateAdminService templateAdmin;

    private long siteId;
    private long adminId;
    private Template template;

    private static final TemplateColumn NOTE =
            new TemplateColumn(
                    null, "note", "Note", "ملاحظة", ColumnType.TEXT, false, null, null, null);

    private static KpiDefinition kpi(String code, Aggregation aggregation, String column) {
        return new KpiDefinition(null, code, code, code, aggregation, column, null, null, null);
    }

    @BeforeEach
    void data() {
        TestDatabase.deleteUsersAndSites(jdbc);
        siteId =
                jdbc.sql(
                                "insert into site (code, name_en, name_ar, active) values ('WH-03', 'W3', 'W3', true) returning id")
                        .query(Long.class)
                        .single();
        adminId =
                jdbc.sql(
                                "insert into app_user (email, password_hash, display_name, role, must_change_password)"
                                        + " values ('admin@acme.test', 'x', 'Admin', 'ADMIN', false) returning id")
                        .query(Long.class)
                        .single();
        template =
                templateAdmin.create(
                        adminId,
                        new TemplateInput(
                                "Climate",
                                "المناخ",
                                List.of(
                                        TemplateFixtures.date(),
                                        TemplateFixtures.temperature(),
                                        TemplateFixtures.humidity(),
                                        NOTE),
                                List.of(
                                        TemplateFixtures.avgTemp(),
                                        TemplateFixtures.pctHot(),
                                        kpi("max_humidity", Aggregation.MAX, "humidity_pct"),
                                        kpi("notes", Aggregation.COUNT, "note")),
                                Set.of(siteId)));
    }

    /**
     * This class shares its Spring context, and so its database, with tests that expect no users
     * (e.g. FirstAdminBootstrapTests): leave nothing behind.
     */
    @AfterEach
    void cleanUp() {
        TestDatabase.deleteUsersAndSites(jdbc);
    }

    private long kpiId(String code) {
        return template.kpis().stream()
                .filter(k -> k.code().equals(code))
                .findFirst()
                .orElseThrow()
                .id();
    }

    /** Inserts an upload and its rows as F4.3b will: row values keyed by column key. */
    private long upload(
            YearMonth month, int version, String status, List<Map<String, Object>> rows) {
        long id =
                jdbc.sql(
                                "insert into upload (site_id, template_id, period_month, version, status, file_name,"
                                        + " file_size, row_count, uploaded_by) values (?, ?, ?, ?, ?, 'f.xlsx', 100, ?, ?)"
                                        + " returning id")
                        .params(
                                siteId,
                                template.id(),
                                Date.valueOf(month.atDay(1)),
                                version,
                                status,
                                rows.size(),
                                adminId)
                        .query(Long.class)
                        .single();
        int rowNo = 2;
        for (Map<String, Object> row : rows) {
            jdbc.sql("insert into data_row (upload_id, row_no, row_values) values (?, ?, ?::jsonb)")
                    .params(id, rowNo++, json.writeValueAsString(row))
                    .update();
        }
        return id;
    }

    private static Map<String, Object> row(String date, String temp, String humidity) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("reading_date", date);
        if (temp != null) {
            row.put("temperature_c", new BigDecimal(temp));
        }
        row.put("humidity_pct", new BigDecimal(humidity));
        return row;
    }

    private List<KpiAlert> recalculate(long uploadId, YearMonth month) {
        return tx.execute(
                s -> kpis.recalculateUpload(new UploadRef(uploadId, template.id(), siteId, month)));
    }

    private Map<String, Object> stored(String code, YearMonth month) {
        return jdbc.sql(
                        "select upload_id, value, part_a, part_b, severity from kpi_value"
                                + " where kpi_id = ? and site_id = ? and period_month = ?")
                .params(kpiId(code), siteId, Date.valueOf(month.atDay(1)))
                .query()
                .singleRow();
    }

    @Test
    void US09_recalculateUploadStoresKpisWithTheirParts() {
        long id =
                upload(
                        OCT,
                        1,
                        "ACTIVE",
                        List.of(
                                row("2026-10-01", "20", "40"),
                                row("2026-10-02", "31", "55"),
                                row("2026-10-03", null, "60"),
                                row("2026-10-04", "35.5", "50")));
        List<KpiAlert> alerts = recalculate(id, OCT);

        assertThat(alerts).isEmpty(); // no thresholds until F7: everything is OK (D-8)
        Map<String, Object> avg = stored("avg_temp", OCT);
        assertThat((BigDecimal) avg.get("value")).isEqualByComparingTo("28.8333"); // 86.5 / 3
        assertThat((BigDecimal) avg.get("part_a")).isEqualByComparingTo("86.5");
        assertThat((BigDecimal) avg.get("part_b")).isEqualByComparingTo("3");
        assertThat(avg.get("severity")).isEqualTo("OK");
        assertThat(avg.get("upload_id")).isEqualTo(id);

        assertThat((BigDecimal) stored("pct_temp_hot", OCT).get("value"))
                .isEqualByComparingTo("66.6667");
        assertThat((BigDecimal) stored("max_humidity", OCT).get("value"))
                .isEqualByComparingTo("60");
        // the note column has no values this month: that KPI gets no row (spec F4 §2)
        assertThat(
                        jdbc.sql("select count(*) from kpi_value where kpi_id = ?")
                                .param(kpiId("notes"))
                                .query(Long.class)
                                .single())
                .isZero();
    }

    @Test
    void BR06_thresholdGivesSeverityAndAlert() {
        jdbc.sql("insert into kpi_threshold values (?, 'ABOVE', 25, 28)")
                .param(kpiId("avg_temp"))
                .update();
        jdbc.sql("insert into kpi_threshold values (?, 'BELOW', 70, 65)")
                .param(kpiId("max_humidity"))
                .update();
        long id =
                upload(
                        OCT,
                        1,
                        "ACTIVE",
                        List.of(row("2026-10-01", "26", "68"), row("2026-10-02", "27", "50")));

        List<KpiAlert> alerts = recalculate(id, OCT);

        assertThat(alerts)
                .extracting(KpiAlert::kpiCode, KpiAlert::severity)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple(
                                "avg_temp", Severity.WARNING), // 26.5 ≥ 25
                        org.assertj.core.groups.Tuple.tuple(
                                "max_humidity", Severity.WARNING)); // 68 ≤ 70
        assertThat(stored("avg_temp", OCT).get("severity")).isEqualTo("WARNING");
        assertThat(stored("pct_temp_hot", OCT).get("severity")).isEqualTo("OK");
    }

    @Test
    void BR04_reuploadReplacesKpiValues() {
        long v1 = upload(OCT, 1, "ACTIVE", List.of(row("2026-10-01", "20", "40")));
        recalculate(v1, OCT);
        jdbc.sql("update upload set status = 'SUPERSEDED' where id = ?").param(v1).update();
        long v2 =
                upload(
                        OCT,
                        2,
                        "ACTIVE",
                        List.of(row("2026-10-01", "30", "40"), row("2026-10-02", "32", "40")));

        recalculate(v2, OCT);

        Map<String, Object> avg = stored("avg_temp", OCT); // singleRow: exactly one value left
        assertThat(avg.get("upload_id")).isEqualTo(v2);
        assertThat((BigDecimal) avg.get("value")).isEqualByComparingTo("31");
        assertThat(
                        jdbc.sql("select count(*) from kpi_value where upload_id = ?")
                                .param(v1)
                                .query(Long.class)
                                .single())
                .isZero();
    }

    @Test
    void BR04_kpiChangeOnLockedTemplateRecalculatesStoredMonths() {
        long oct =
                upload(
                        OCT,
                        1,
                        "ACTIVE",
                        List.of(row("2026-10-01", "20", "40"), row("2026-10-02", "30", "40")));
        long nov =
                upload(
                        NOV,
                        1,
                        "ACTIVE",
                        List.of(row("2026-11-01", "10", "40"), row("2026-11-02", "12", "40")));
        recalculate(oct, OCT);
        recalculate(nov, NOV);
        jdbc.sql("update dataset_template set locked = true where id = ?")
                .param(template.id())
                .update();

        // the admin changes avg_temp into a MAX on the locked template (allowed, spec F3 D-1 / D-2)
        List<KpiDefinition> changed = new ArrayList<>();
        for (KpiDefinition k : template.kpis()) {
            changed.add(
                    k.code().equals("avg_temp")
                            ? new KpiDefinition(
                                    k.id(),
                                    k.code(),
                                    "Max temp",
                                    "أعلى حرارة",
                                    Aggregation.MAX,
                                    k.columnKey(),
                                    null,
                                    null,
                                    k.unit())
                            : k);
        }
        templateAdmin.update(
                adminId,
                template.id(),
                new TemplateInput(
                        template.nameEn(),
                        template.nameAr(),
                        template.columns(),
                        changed,
                        template.siteIds()));

        assertThat((BigDecimal) stored("avg_temp", OCT).get("value")).isEqualByComparingTo("30");
        assertThat((BigDecimal) stored("avg_temp", NOV).get("value")).isEqualByComparingTo("12");
        assertThat(stored("avg_temp", NOV).get("part_b")).isNull(); // MAX has no second part
        // untouched KPIs keep their stored values
        assertThat((BigDecimal) stored("max_humidity", OCT).get("value"))
                .isEqualByComparingTo("40");
    }

    @Test
    void BR04_removingAKpiRemovesItsValues() {
        long id = upload(OCT, 1, "ACTIVE", List.of(row("2026-10-01", "20", "40")));
        recalculate(id, OCT);
        List<KpiDefinition> kept =
                template.kpis().stream().filter(k -> !k.code().equals("max_humidity")).toList();
        templateAdmin.update(
                adminId,
                template.id(),
                new TemplateInput(
                        template.nameEn(),
                        template.nameAr(),
                        template.columns(),
                        kept,
                        template.siteIds()));
        assertThat(
                        jdbc.sql("select count(*) from kpi_value where upload_id = ?")
                                .param(id)
                                .query(Long.class)
                                .single())
                .isEqualTo(2L); // avg_temp, pct_temp_hot (V7 cascade)
    }

    @Test
    void BR01_partialIndexRejectsTwoActiveRowsBySql() {
        upload(OCT, 1, "ACTIVE", List.of(row("2026-10-01", "20", "40")));
        assertThatThrownBy(() -> upload(OCT, 2, "ACTIVE", List.of(row("2026-10-01", "20", "40"))))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ux_upload_active");
        // superseded versions are fine, but a version number is used once
        upload(OCT, 2, "SUPERSEDED", List.of(row("2026-10-01", "20", "40")));
        assertThatThrownBy(
                        () -> upload(OCT, 2, "SUPERSEDED", List.of(row("2026-10-01", "20", "40"))))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uq_upload_version");
    }

    @Test
    void V6_checksGuardMonthsCountsAndRows() {
        assertThatThrownBy(() ->
                        jdbc.sql(
                                        "insert into upload (site_id, template_id, period_month, version, status, file_name,"
                                                + " file_size, row_count, uploaded_by) values (?, ?, '2026-10-02', 1, 'ACTIVE', 'f', 1, 1, ?)")
                                .params(siteId, template.id(), adminId)
                                .update())
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() ->
                        jdbc.sql(
                                        "insert into upload (site_id, template_id, period_month, version, status, file_name,"
                                                + " file_size, row_count, uploaded_by) values (?, ?, '2026-10-01', 1, 'ACTIVE', 'f', 1, 50001, ?)")
                                .params(siteId, template.id(), adminId)
                                .update())
                .isInstanceOf(DataIntegrityViolationException.class);
        long id = upload(OCT, 1, "ACTIVE", List.of(row("2026-10-01", "20", "40")));
        assertThatThrownBy(() ->
                        jdbc.sql("insert into data_row values (?, 9, '[1, 2]'::jsonb)")
                                .param(id)
                                .update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void V7_oneValuePerKpiSiteAndMonth() {
        long id = upload(OCT, 1, "ACTIVE", List.of(row("2026-10-01", "20", "40")));
        recalculate(id, OCT);
        assertThatThrownBy(() ->
                        jdbc.sql(
                                        "insert into kpi_value (upload_id, kpi_id, site_id, period_month, value, part_a, severity)"
                                                + " values (?, ?, ?, '2026-10-01', 1, 1, 'OK')")
                                .params(id, kpiId("avg_temp"), siteId)
                                .update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uq_kpi_value");
    }
}
