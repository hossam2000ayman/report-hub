package dev.hossam.reporthub.analytics;

import static org.assertj.core.api.Assertions.assertThat;

import dev.hossam.reporthub.ApiClient;
import dev.hossam.reporthub.ApiClient.Response;
import dev.hossam.reporthub.TestDatabase;
import dev.hossam.reporthub.TestcontainersConfiguration;
import dev.hossam.reporthub.analytics.domain.MissingUploads;
import dev.hossam.reporthub.datasets.application.TemplateAdminService;
import dev.hossam.reporthub.datasets.application.TemplateAdminService.TemplateInput;
import dev.hossam.reporthub.datasets.domain.Aggregation;
import dev.hossam.reporthub.datasets.domain.KpiDefinition;
import dev.hossam.reporthub.datasets.domain.Template;
import dev.hossam.reporthub.datasets.domain.TemplateFixtures;
import dev.hossam.reporthub.sites.application.CompanySettingsService;
import java.sql.Date;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

/**
 * US-09…US-11, US-14 (alerts panel), BR-05, BR-06, BR-13 and the period rules of spec F5, on real
 * PostgreSQL. KPI values are written straight into {@code upload} / {@code kpi_value} so every
 * number in a scenario is exact.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class DashboardTests {

    private static final String PASSWORD = "correct-horse-1";
    private static final YearMonth AUG = YearMonth.of(2026, 8);
    private static final YearMonth SEP = YearMonth.of(2026, 9);
    private static final YearMonth OCT = YearMonth.of(2026, 10);

    @Value("${local.server.port}")
    int port;

    @Autowired JdbcClient jdbc;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired TemplateAdminService templateAdmin;
    @Autowired CompanySettingsService company;

    private long wh1;
    private long wh2;
    private long wh5;
    private long wh7;
    private long wh14;
    private long adminId;
    private Template climate;
    private long avgTemp;
    private long pctHot;
    private long maxHumidity;

    @BeforeEach
    void data() {
        TestDatabase.deleteUsersAndSites(jdbc);
        wh1 = site("WH-01", true);
        wh2 = site("WH-02", true);
        wh5 = site("WH-05", true);
        wh7 = site("WH-07", false); // deactivated
        wh14 = site("WH-14", true); // not assigned to Climate
        adminId = user("admin@acme.test", "ADMIN", List.of());
        user("nour@acme.test", "VIEWER", List.of(wh1, wh2));
        user("sara@acme.test", "UPLOADER", List.of(wh1));
        user("lonely@acme.test", "VIEWER", List.of());
        // WH-07 is assigned while still active, then deactivated
        jdbc.sql("update site set active = true where id = ?").param(wh7).update();
        climate =
                templateAdmin.create(
                        adminId,
                        new TemplateInput(
                                "Climate",
                                "المناخ",
                                List.of(
                                        TemplateFixtures.date(),
                                        TemplateFixtures.temperature(),
                                        TemplateFixtures.humidity()),
                                List.of(
                                        TemplateFixtures.avgTemp(),
                                        TemplateFixtures.pctHot(),
                                        new KpiDefinition(
                                                null,
                                                "max_humidity",
                                                "Max humidity",
                                                "أقصى رطوبة",
                                                Aggregation.MAX,
                                                "humidity_pct",
                                                null,
                                                null,
                                                "%")),
                                Set.of(wh1, wh2, wh5, wh7)));
        jdbc.sql("update site set active = false where id = ?").param(wh7).update();
        avgTemp = kpi("avg_temp");
        pctHot = kpi("pct_temp_hot");
        maxHumidity = kpi("max_humidity");
    }

    /** Shared database with other test classes: leave nothing behind. */
    @AfterEach
    void cleanUp() {
        TestDatabase.deleteUsersAndSites(jdbc);
    }

    private long site(String code, boolean active) {
        return jdbc.sql(
                        "insert into site (code, name_en, name_ar, active) values (?, ?, ?, ?) returning id")
                .params(code, code, code, active)
                .query(Long.class)
                .single();
    }

    private long user(String email, String role, List<Long> sites) {
        long id =
                jdbc.sql(
                                "insert into app_user (email, password_hash, display_name, role, must_change_password)"
                                        + " values (?, ?, ?, ?, false) returning id")
                        .params(email, passwordEncoder.encode(PASSWORD), email, role)
                        .query(Long.class)
                        .single();
        sites.forEach(s -> jdbc.sql("insert into user_site values (?, ?)").params(id, s).update());
        return id;
    }

    private long kpi(String code) {
        return climate.kpis().stream()
                .filter(k -> k.code().equals(code))
                .findFirst()
                .orElseThrow()
                .id();
    }

    private long upload(long site, YearMonth month, int version, String status) {
        return jdbc.sql(
                        "insert into upload (site_id, template_id, period_month, version, status, file_name,"
                                + " file_size, row_count, uploaded_by) values (?, ?, ?, ?, ?, 'f.csv', 100, 1, ?)"
                                + " returning id")
                .params(site, climate.id(), Date.valueOf(month.atDay(1)), version, status, adminId)
                .query(Long.class)
                .single();
    }

    /** One stored KPI value, as F4 writes it. */
    private void value(
            long upload,
            long kpi,
            long site,
            YearMonth month,
            String value,
            String partA,
            String partB,
            String severity) {
        jdbc.sql(
                        "insert into kpi_value (upload_id, kpi_id, site_id, period_month, value, part_a, part_b,"
                                + " severity) values (?, ?, ?, ?, ?::numeric, ?::numeric, ?::numeric, ?)")
                .params(
                        upload,
                        kpi,
                        site,
                        Date.valueOf(month.atDay(1)),
                        value,
                        partA,
                        partB,
                        severity)
                .update();
    }

    /** WH-01: 3,000 readings at 20.0 °C; WH-02: 1,000 readings at 30.0 °C (spec F5 §2). */
    private void octoberForWh1AndWh2() {
        long u1 = upload(wh1, OCT, 1, "ACTIVE");
        value(u1, avgTemp, wh1, OCT, "20", "60000", "3000", "OK");
        value(u1, pctHot, wh1, OCT, "10", "300", "3000", "OK");
        value(u1, maxHumidity, wh1, OCT, "70", "70", null, "OK");
        long u2 = upload(wh2, OCT, 1, "ACTIVE");
        value(u2, avgTemp, wh2, OCT, "30", "30000", "1000", "CRITICAL");
        value(u2, pctHot, wh2, OCT, "50", "500", "1000", "OK");
        value(u2, maxHumidity, wh2, OCT, "80", "80", null, "OK");
    }

    private void threshold(long kpi, String direction, String warning, String critical) {
        jdbc.sql(
                        "insert into kpi_threshold (kpi_id, direction, warning_value, critical_value)"
                                + " values (?, ?, ?::numeric, ?::numeric)")
                .params(kpi, direction, warning, critical)
                .update();
    }

    private ApiClient signedIn(String email) {
        ApiClient client = new ApiClient(port);
        assertThat(client.signIn(email, PASSWORD).status()).isEqualTo(200);
        return client;
    }

    private Response dashboard(ApiClient client, String from, String to, String siteIds) {
        return client.get(
                "/api/dashboard?templateId="
                        + climate.id()
                        + "&from="
                        + from
                        + "&to="
                        + to
                        + (siteIds == null ? "" : "&siteIds=" + siteIds));
    }

    private static double num(Response r, String path) {
        return ((Number) r.json(path)).doubleValue();
    }

    @Test
    void US09_cardsAcrossSitesAndMonths() {
        octoberForWh1AndWh2();
        threshold(avgTemp, "ABOVE", "22", "30");

        Response r = dashboard(signedIn("admin@acme.test"), "2026-10", "2026-10", null);

        assertThat(r.status()).isEqualTo(200);
        List<Integer> ids = r.json("$.kpis[*].kpiId");
        assertThat(ids).containsExactly((int) avgTemp, (int) pctHot, (int) maxHumidity);
        // weighted by readings: 90,000 / 4,000 = 22.5, not (20 + 30) / 2
        assertThat(num(r, "$.kpis[0].value")).isEqualTo(22.5);
        assertThat((String) r.json("$.kpis[0].severity")).isEqualTo("WARNING"); // BR-06, roll-up
        assertThat((String) r.json("$.kpis[0].unit")).isEqualTo("°C");
        assertThat((String) r.json("$.kpis[0].nameAr")).isEqualTo("متوسط الحرارة");
        assertThat((String) r.json("$.kpis[0].threshold.direction")).isEqualTo("ABOVE");
        assertThat(num(r, "$.kpis[0].threshold.warningValue")).isEqualTo(22);
        assertThat(num(r, "$.kpis[0].threshold.criticalValue")).isEqualTo(30);
        assertThat(num(r, "$.kpis[1].value")).isEqualTo(20); // 800 of 4,000 readings
        assertThat(num(r, "$.kpis[2].value")).isEqualTo(80); // max of maxes
        assertThat((Object) r.json("$.kpis[1].threshold")).isNull();
        assertThat((String) r.json("$.kpis[1].severity")).isEqualTo("OK");
    }

    @Test
    void US09_noDataInPeriod() {
        Response r = dashboard(signedIn("admin@acme.test"), "2026-01", "2026-03", null);

        assertThat(r.status()).isEqualTo(200);
        List<Object> values = r.json("$.kpis[*].value");
        assertThat(values).hasSize(3).containsOnlyNulls();
        assertThat((List<?>) r.json("$.trend")).isEmpty();
        assertThat((List<?>) r.json("$.bySite")).isEmpty();
        assertThat((List<?>) r.json("$.alerts")).isEmpty();
        assertThat((Integer) r.json("$.totalAlerts")).isZero();
    }

    @Test
    void US10_trendHasOnePointPerMonthWithData() {
        long a = upload(wh1, AUG, 1, "ACTIVE");
        value(a, avgTemp, wh1, AUG, "25", "75000", "3000", "OK");
        long b = upload(wh2, AUG, 1, "ACTIVE");
        value(b, avgTemp, wh2, AUG, "35", "35000", "1000", "OK");
        octoberForWh1AndWh2(); // September has no data: a gap, not a zero
        threshold(avgTemp, "ABOVE", "25", "30");

        Response r = dashboard(signedIn("admin@acme.test"), "2026-08", "2026-10", null);

        List<Map<String, Object>> points = r.json("$.trend[?(@.kpiId == " + avgTemp + ")]");
        assertThat(points).extracting(p -> p.get("month")).containsExactly("2026-08", "2026-10");
        assertThat(points)
                .extracting(p -> ((Number) p.get("value")).doubleValue())
                .containsExactly(27.5, 22.5);
        assertThat(points).extracting(p -> p.get("severity")).containsExactly("WARNING", "OK");
    }

    @Test
    void US10_bySiteOneBarPerSite() {
        octoberForWh1AndWh2();
        long sep = upload(wh1, SEP, 1, "ACTIVE");
        value(sep, avgTemp, wh1, SEP, "24", "24000", "1000", "OK");
        threshold(avgTemp, "ABOVE", "25", "30");

        Response r = dashboard(signedIn("admin@acme.test"), "2026-09", "2026-10", null);

        List<Map<String, Object>> bars = r.json("$.bySite[?(@.kpiId == " + avgTemp + ")]");
        assertThat(bars)
                .extracting(b -> ((Number) b.get("siteId")).longValue())
                .containsExactly(wh1, wh2);
        // WH-01 over both months: (60,000 + 24,000) / 4,000 = 21
        assertThat(bars)
                .extracting(b -> ((Number) b.get("value")).doubleValue())
                .containsExactly(21.0, 30.0);
        assertThat(bars).extracting(b -> b.get("severity")).containsExactly("OK", "CRITICAL");
    }

    @Test
    void US11_missingListsAssignedActiveSitesWithoutUpload() {
        octoberForWh1AndWh2();
        // WH-02 has only an old version left: an upload that isn't ACTIVE doesn't count
        jdbc.sql("update upload set status = 'SUPERSEDED' where site_id = ?").param(wh2).update();
        upload(wh5, OCT, 1, "ACTIVE");
        upload(wh1, SEP, 1, "ACTIVE"); // another month doesn't count either

        Response r = dashboard(signedIn("admin@acme.test"), "2026-01", "2026-10", null);

        assertThat((String) r.json("$.missing.month")).isEqualTo("2026-10");
        List<Integer> missing = r.json("$.missing.siteIds");
        assertThat(missing).containsExactly((int) wh2);
    }

    @Test
    void BR13_inactiveAndUnassignedSitesNeverMissing() {
        Response r = dashboard(signedIn("admin@acme.test"), "2026-10", "2026-10", null);

        List<Integer> missing = r.json("$.missing.siteIds");
        // WH-07 is deactivated and WH-14 isn't assigned: neither is ever "missing"
        assertThat(missing)
                .containsExactly((int) wh1, (int) wh2, (int) wh5)
                .doesNotContain((int) wh7, (int) wh14);
    }

    @Test
    void BR13_periodWithNoCompleteMonthHasNullMissing() {
        YearMonth current = MissingUploads.currentMonth(Instant.now(), company.zone());

        Response r =
                dashboard(
                        signedIn("admin@acme.test"), current.toString(), current.toString(), null);

        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body()).contains("\"missing\":null");
    }

    @Test
    void BR13_deactivatedSiteHistoryStillCounts() {
        long u = upload(wh7, OCT, 1, "ACTIVE");
        value(u, avgTemp, wh7, OCT, "40", "40000", "1000", "CRITICAL");

        Response r = dashboard(signedIn("admin@acme.test"), "2026-10", "2026-10", null);

        assertThat(num(r, "$.kpis[0].value")).isEqualTo(40);
        List<Integer> alertSites = r.json("$.alerts[*].siteId");
        assertThat(alertSites).containsExactly((int) wh7);
    }

    @Test
    void BR05_viewerSeesOnlyAssignedSitesInEveryPart() {
        octoberForWh1AndWh2();
        long u5 = upload(wh5, OCT, 1, "ACTIVE");
        value(u5, avgTemp, wh5, OCT, "50", "50000", "1000", "CRITICAL");
        value(u5, maxHumidity, wh5, OCT, "99", "99", null, "OK");

        Response r = dashboard(signedIn("nour@acme.test"), "2026-10", "2026-10", null);

        assertThat(r.status()).isEqualTo(200);
        assertThat(num(r, "$.kpis[0].value")).isEqualTo(22.5); // WH-05 not mixed in
        assertThat(num(r, "$.kpis[2].value")).isEqualTo(80);
        List<Integer> barSites = r.json("$.bySite[*].siteId");
        assertThat(barSites).containsOnly((int) wh1, (int) wh2);
        List<Integer> alertSites = r.json("$.alerts[*].siteId");
        assertThat(alertSites).containsExactly((int) wh2);
        assertThat((Integer) r.json("$.totalAlerts")).isEqualTo(1);
        assertThat((List<?>) r.json("$.missing.siteIds")).isEmpty(); // WH-05 is missing? not hers

        // asking for one of her own sites narrows further
        Response one = dashboard(signedIn("nour@acme.test"), "2026-10", "2026-10", "" + wh1);
        assertThat(num(one, "$.kpis[0].value")).isEqualTo(20);
    }

    @Test
    void BR05_unassignedSiteFilterIs403() {
        ApiClient nour = signedIn("nour@acme.test");

        Response other = dashboard(nour, "2026-10", "2026-10", wh1 + "," + wh5);
        Response unknown = dashboard(nour, "2026-10", "2026-10", "999999");

        assertThat(other.status()).isEqualTo(403);
        assertThat((String) other.json("$.code")).isEqualTo("SITE_NOT_ASSIGNED");
        // an unknown id gets the same answer, so ids can't be probed
        assertThat(unknown.status()).isEqualTo(403);
        assertThat((String) unknown.json("$.code")).isEqualTo("SITE_NOT_ASSIGNED");

        Response admin = dashboard(signedIn("admin@acme.test"), "2026-10", "2026-10", "999999");
        assertThat(admin.status()).isEqualTo(400);
        assertThat((String) admin.json("$.errors[0].column")).isEqualTo("siteIds");
        assertThat((String) admin.json("$.errors[0].code")).isEqualTo("UNKNOWN_ID");
    }

    @Test
    void BR05_userWithoutSitesGetsEmptyData() {
        octoberForWh1AndWh2();

        Response r = dashboard(signedIn("lonely@acme.test"), "2026-10", "2026-10", null);

        assertThat(r.status()).isEqualTo(200);
        assertThat((List<?>) r.json("$.bySite")).isEmpty();
        assertThat((List<?>) r.json("$.alerts")).isEmpty();
        List<Object> values = r.json("$.kpis[*].value");
        assertThat(values).containsOnlyNulls();
    }

    @Test
    void US14_alertsNewestFirstCappedAt200() {
        // 3 sites × 24 months × 3 KPIs = 216 alerts
        jdbc.sql(
                        "insert into upload (site_id, template_id, period_month, version, status, file_name,"
                                + " file_size, row_count, uploaded_by)"
                                + " select s, ?, m, 1, 'ACTIVE', 'f.csv', 100, 1, ? from unnest(?) s,"
                                + " generate_series(date '2024-11-01', date '2026-10-01', interval '1 month') m")
                .params(climate.id(), adminId, new Long[] {wh1, wh2, wh5})
                .update();
        jdbc.sql(
                        "insert into kpi_value (upload_id, kpi_id, site_id, period_month, value, part_a, part_b, severity)"
                                + " select u.id, k, u.site_id, u.period_month, 1, 1, null,"
                                + " case when u.site_id = ? then 'CRITICAL' else 'WARNING' end"
                                + " from upload u, unnest(?) k where u.template_id = ?")
                .params(wh2, new Long[] {avgTemp, pctHot, maxHumidity}, climate.id())
                .update();

        Response r = dashboard(signedIn("admin@acme.test"), "2024-11", "2026-10", null);

        assertThat((Integer) r.json("$.totalAlerts")).isEqualTo(216);
        List<String> months = r.json("$.alerts[*].month");
        assertThat(months).hasSize(200);
        assertThat(months.getFirst()).isEqualTo("2026-10");
        assertThat(months).isSortedAccordingTo(java.util.Comparator.reverseOrder());
        // inside a month, critical first
        assertThat((String) r.json("$.alerts[0].severity")).isEqualTo("CRITICAL");
        assertThat((Integer) r.json("$.alerts[0].siteId")).isEqualTo((int) wh2);
        assertThat((String) r.json("$.alerts[0].kpiCode")).isEqualTo("avg_temp");
    }

    @Test
    void US10_periodRulesFromToFutureTooLong() {
        ApiClient admin = signedIn("admin@acme.test");

        Response after = dashboard(admin, "2026-10", "2026-09", null);
        assertThat(after.status()).isEqualTo(400);
        assertThat((String) after.json("$.errors[0].column")).isEqualTo("from");
        assertThat((String) after.json("$.errors[0].code")).isEqualTo("FROM_AFTER_TO");

        Response tooLong = dashboard(admin, "2023-01", "2026-01", null);
        assertThat((String) tooLong.json("$.errors[0].code")).isEqualTo("PERIOD_TOO_LONG");

        Response future = dashboard(admin, "2999-01", "2999-01", null);
        assertThat((String) future.json("$.errors[0].column")).isEqualTo("to");
        assertThat((String) future.json("$.errors[0].code")).isEqualTo("FUTURE_MONTH");

        Response bad = dashboard(admin, "2026-1", "2026-10", null);
        assertThat((String) bad.json("$.errors[0].code")).isEqualTo("INVALID");

        Response noTemplate = admin.get("/api/dashboard?from=2026-10&to=2026-10");
        assertThat(noTemplate.status()).isEqualTo(400);
        assertThat((String) noTemplate.json("$.errors[0].column")).isEqualTo("templateId");
        assertThat((String) noTemplate.json("$.errors[0].code")).isEqualTo("REQUIRED");

        Response unknown = admin.get("/api/dashboard?templateId=999999&from=2026-10&to=2026-10");
        assertThat(unknown.status()).isEqualTo(404);
        assertThat((String) unknown.json("$.code")).isEqualTo("NOT_FOUND");

        Response tooManySites =
                dashboard(
                        admin,
                        "2026-10",
                        "2026-10",
                        String.join(
                                ",",
                                java.util.stream.IntStream.rangeClosed(1, 1001)
                                        .mapToObj(String::valueOf)
                                        .toList()));
        assertThat(tooManySites.status()).isEqualTo(400);
        assertThat((String) tooManySites.json("$.errors[0].code")).isEqualTo("TOO_MANY");
    }

    @ParameterizedTest(name = "{0} → {1}")
    @CsvSource({
        "anonymous, 401",
        "nour@acme.test, 200",
        "sara@acme.test, 200",
        "admin@acme.test, 200",
    })
    void BR05_whoMayOpenTheDashboard(String who, int status) {
        ApiClient client;
        if (who.equals("anonymous")) {
            client = new ApiClient(port);
            client.get("/api/me");
        } else {
            client = signedIn(who);
        }

        assertThat(dashboard(client, "2026-10", "2026-10", null).status()).isEqualTo(status);
    }
}
