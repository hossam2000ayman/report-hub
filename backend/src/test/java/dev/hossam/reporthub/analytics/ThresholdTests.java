package dev.hossam.reporthub.analytics;

import static org.assertj.core.api.Assertions.assertThat;

import dev.hossam.reporthub.ApiClient;
import dev.hossam.reporthub.ApiClient.Response;
import dev.hossam.reporthub.TestDatabase;
import dev.hossam.reporthub.TestcontainersConfiguration;
import dev.hossam.reporthub.analytics.application.ThresholdService;
import dev.hossam.reporthub.analytics.application.ThresholdService.ThresholdInput;
import dev.hossam.reporthub.datasets.application.TemplateAdminService;
import dev.hossam.reporthub.datasets.application.TemplateAdminService.TemplateInput;
import dev.hossam.reporthub.datasets.domain.Template;
import dev.hossam.reporthub.datasets.domain.TemplateFixtures;
import dev.hossam.reporthub.ingestion.TestSpreadsheets;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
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
import org.springframework.transaction.support.TransactionTemplate;

/** US-13, US-14, BR-06, BR-09 (D-4) and BR-12 on real PostgreSQL. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class ThresholdTests {

    private static final String PASSWORD = "correct-horse-1";
    private static final YearMonth JULY = YearMonth.of(2026, 7);

    @Value("${local.server.port}")
    int port;

    @Autowired JdbcClient jdbc;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired TemplateAdminService templateAdmin;
    @Autowired ThresholdService thresholds;
    @Autowired TransactionTemplate tx;

    private long wh7;
    private long adminId;
    private Template climate;
    private long avgTemp;
    private long pctHot;

    @BeforeEach
    void data() {
        TestDatabase.deleteUsersAndSites(jdbc);
        wh7 =
                jdbc.sql(
                                "insert into site (code, name_en, name_ar, active) values ('WH-07', 'W7', 'W7', true)"
                                        + " returning id")
                        .query(Long.class)
                        .single();
        adminId = user("admin@acme.test", "ADMIN", List.of());
        user("sara@acme.test", "UPLOADER", List.of(wh7));
        user("vera@acme.test", "VIEWER", List.of(wh7));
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
                                List.of(TemplateFixtures.avgTemp(), TemplateFixtures.pctHot()),
                                Set.of(wh7)));
        avgTemp = climate.kpis().get(0).id();
        pctHot = climate.kpis().get(1).id();
    }

    @AfterEach
    void cleanUp() {
        TestDatabase.deleteUsersAndSites(jdbc);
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

    private ApiClient signedIn(String email) {
        ApiClient client = new ApiClient(port);
        assertThat(client.signIn(email, PASSWORD).status()).isEqualTo(200);
        return client;
    }

    /** One stored month per value: months 2024-11 onwards, all OK before any threshold. */
    private void storedMonths(String... values) {
        YearMonth month = YearMonth.of(2024, 11);
        for (String v : values) {
            long upload =
                    jdbc.sql(
                                    "insert into upload (site_id, template_id, period_month, version, status, file_name,"
                                            + " file_size, row_count, uploaded_by) values (?, ?, ?, 1, 'ACTIVE', 'f.csv', 9,"
                                            + " 1, ?) returning id")
                            .params(wh7, climate.id(), Date.valueOf(month.atDay(1)), adminId)
                            .query(Long.class)
                            .single();
            jdbc.sql(
                            "insert into kpi_value (upload_id, kpi_id, site_id, period_month, value, part_a,"
                                    + " part_b, severity) values (?, ?, ?, ?, ?::numeric, ?::numeric, 1, 'OK')")
                    .params(upload, avgTemp, wh7, Date.valueOf(month.atDay(1)), v, v)
                    .update();
            month = month.plusMonths(1);
        }
    }

    private Map<String, Long> severities() {
        return jdbc
                .sql("select severity, count(*) from kpi_value where kpi_id = ? group by severity")
                .param(avgTemp)
                .query((rs, n) -> Map.entry(rs.getString(1), rs.getLong(2)))
                .list()
                .stream()
                .collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    private long audits(String action) {
        return jdbc.sql("select count(*) from audit_log where action = ?")
                .param(action)
                .query(Long.class)
                .single();
    }

    private static String body(String direction, String warning, String critical) {
        return "{\"direction\":\""
                + direction
                + "\",\"warningValue\":"
                + warning
                + ",\"criticalValue\":"
                + critical
                + "}";
    }

    @Test
    void BR12_setThresholdRemarksAllStoredMonths_countsReturned() {
        storedMonths("29.9", "30", "34.9", "35", "41", "12");

        Response r =
                signedIn("admin@acme.test")
                        .put("/api/thresholds/" + avgTemp, body("ABOVE", "30", "35"));

        assertThat(r.status()).isEqualTo(200);
        assertThat((Integer) r.json("$.kpiId")).isEqualTo((int) avgTemp);
        assertThat((String) r.json("$.kpiCode")).isEqualTo("avg_temp");
        assertThat((String) r.json("$.threshold.direction")).isEqualTo("ABOVE");
        assertThat((Integer) r.json("$.recalculated.warning")).isEqualTo(2);
        assertThat((Integer) r.json("$.recalculated.critical")).isEqualTo(2);
        assertThat(severities())
                .containsEntry("OK", 2L)
                .containsEntry("WARNING", 2L)
                .containsEntry("CRITICAL", 2L);
        // and the other KPI is untouched
        Response list =
                signedIn("vera@acme.test").get("/api/thresholds?templateId=" + climate.id());
        assertThat((Object) list.json("$[1].threshold")).isNull();
    }

    @Test
    void BR06_belowThresholdsToo() {
        storedMonths("41", "40", "30");

        thresholds.set(adminId, avgTemp, new ThresholdInput("BELOW", bd("40"), bd("30")));

        assertThat(severities())
                .containsEntry("OK", 1L)
                .containsEntry("WARNING", 1L)
                .containsEntry("CRITICAL", 1L);
    }

    @Test
    void BR12_removeThresholdMakesAllOk() {
        storedMonths("31", "36");
        thresholds.set(adminId, avgTemp, new ThresholdInput("ABOVE", bd("30"), bd("35")));

        Response r = signedIn("admin@acme.test").delete("/api/thresholds/" + avgTemp);

        assertThat(r.status()).isEqualTo(204);
        assertThat(severities()).containsOnlyKeys("OK");
        assertThat(audits("THRESHOLD_REMOVED")).isEqualTo(1);
        // removing again: nothing to do, same answer, no second audit entry
        assertThat(signedIn("admin@acme.test").delete("/api/thresholds/" + avgTemp).status())
                .isEqualTo(204);
        assertThat(audits("THRESHOLD_REMOVED")).isEqualTo(1);
    }

    @Test
    void BR12_sameThresholdAgainIsNoOp() {
        storedMonths("31");
        ThresholdInput input = new ThresholdInput("ABOVE", bd("30"), bd("35"));
        thresholds.set(adminId, avgTemp, input);
        jdbc.sql("update kpi_value set severity = 'OK'").update(); // would be fixed by a re-mark

        var again =
                thresholds.set(
                        adminId, avgTemp, new ThresholdInput("ABOVE", bd("30.0"), bd("35.00")));

        assertThat(severities()).containsOnlyKeys("OK"); // no re-mark happened
        assertThat(again.recalculated().warning()).isZero();
        assertThat(audits("THRESHOLD_UPDATED")).isEqualTo(1);
    }

    @Test
    void BR09_thresholdChangesAudited() {
        thresholds.set(adminId, avgTemp, new ThresholdInput("ABOVE", bd("30"), bd("35")));
        thresholds.set(adminId, avgTemp, new ThresholdInput("ABOVE", bd("28"), bd("35")));

        String details =
                jdbc.sql(
                                "select details::text from audit_log where action = 'THRESHOLD_UPDATED'"
                                        + " order by id desc limit 1")
                        .query(String.class)
                        .single();
        assertThat(details)
                .contains("\"old\"")
                .contains("\"new\"")
                .contains("28")
                .contains("avg_temp");
        Long actor =
                jdbc.sql(
                                "select actor_id from audit_log where action = 'THRESHOLD_UPDATED' limit 1")
                        .query(Long.class)
                        .single();
        assertThat(actor).isEqualTo(adminId);
    }

    @Test
    void US13_validationAndNotFound() {
        ApiClient admin = signedIn("admin@acme.test");

        Response order = admin.put("/api/thresholds/" + avgTemp, body("ABOVE", "35", "30"));
        assertThat(order.status()).isEqualTo(400);
        assertThat((String) order.json("$.errors[0].column")).isEqualTo("criticalValue");
        assertThat((String) order.json("$.errors[0].code")).isEqualTo("WRONG_ORDER");

        Response missing = admin.put("/api/thresholds/" + avgTemp, "{\"direction\":\"ABOVE\"}");
        assertThat(missing.status()).isEqualTo(400);
        List<String> codes = missing.json("$.errors[*].code");
        assertThat(codes).containsExactly("REQUIRED", "REQUIRED");

        assertThat(admin.put("/api/thresholds/999999", body("ABOVE", "1", "2")).status())
                .isEqualTo(404);
        assertThat(admin.delete("/api/thresholds/999999").status()).isEqualTo(404);
        assertThat(admin.get("/api/thresholds?templateId=999999").status()).isEqualTo(404);
        Response noTemplate = admin.get("/api/thresholds");
        assertThat(noTemplate.status()).isEqualTo(400);
    }

    @Test
    void US14_uploadResultListsItsAlerts_BR06_reuploadReplacesMonthAlerts() {
        thresholds.set(adminId, avgTemp, new ThresholdInput("ABOVE", bd("30"), bd("35")));
        ApiClient sara = signedIn("sara@acme.test");
        Map<String, String> form =
                Map.of(
                        "siteId", "" + wh7,
                        "templateId", "" + climate.id(),
                        "month", JULY.toString());

        Response hot =
                sara.postFile(
                        "/api/uploads",
                        form,
                        "file",
                        "july.csv",
                        TestSpreadsheets.csv(
                                "Date,Temperature (°C),Humidity (%)\n2026-07-01,36.2,50\n"),
                        "text/csv",
                        true);

        assertThat(hot.status()).isEqualTo(201);
        assertThat((String) hot.json("$.alerts[0].kpiCode")).isEqualTo("avg_temp");
        assertThat((String) hot.json("$.alerts[0].severity")).isEqualTo("CRITICAL");
        assertThat(((Number) hot.json("$.alerts[0].value")).doubleValue()).isEqualTo(36.2);

        Response fixed =
                sara.postFile(
                        "/api/uploads",
                        form,
                        "file",
                        "july-fixed.csv",
                        TestSpreadsheets.csv(
                                "Date,Temperature (°C),Humidity (%)\n2026-07-01,28,50\n"),
                        "text/csv",
                        true);

        assertThat(fixed.status()).isEqualTo(201);
        assertThat((List<?>) fixed.json("$.alerts")).isEmpty();
        assertThat(severities()).containsOnlyKeys("OK"); // the month has no alert any more
    }

    @Test
    void BR12_thresholdChangeAndUploadAreSerialized() throws Exception {
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        // an upload in progress holds the template row lock (F3 D-6)
        CompletableFuture<Void> upload =
                CompletableFuture.runAsync(() ->
                        tx.executeWithoutResult(status -> {
                            jdbc.sql("select id from dataset_template where id = ? for update")
                                    .param(climate.id())
                                    .query(Long.class)
                                    .single();
                            locked.countDown();
                            try {
                                release.await(10, TimeUnit.SECONDS);
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                            }
                        }));
        assertThat(locked.await(5, TimeUnit.SECONDS)).isTrue();

        CompletableFuture<?> change =
                CompletableFuture.runAsync(() ->
                        thresholds.set(
                                adminId, avgTemp, new ThresholdInput("ABOVE", bd("30"), bd("35"))));
        Thread.sleep(500);
        assertThat(change).isNotDone(); // waits for the upload's transaction

        release.countDown();
        upload.get(5, TimeUnit.SECONDS);
        change.get(5, TimeUnit.SECONDS);
        assertThat(
                        jdbc.sql("select count(*) from kpi_threshold where kpi_id = ?")
                                .param(avgTemp)
                                .query(Long.class)
                                .single())
                .isEqualTo(1);
    }

    @Test
    void US13_listGivesEveryKpiWithItsThreshold() {
        thresholds.set(adminId, pctHot, new ThresholdInput("ABOVE", bd("10"), bd("25")));

        Response r = signedIn("vera@acme.test").get("/api/thresholds?templateId=" + climate.id());

        assertThat(r.status()).isEqualTo(200);
        List<String> codes = r.json("$[*].kpiCode");
        assertThat(codes).containsExactly("avg_temp", "pct_temp_hot");
        assertThat((Object) r.json("$[0].threshold")).isNull();
        assertThat(((Number) r.json("$[1].threshold.criticalValue")).intValue()).isEqualTo(25);
        assertThat((String) r.json("$[1].unit")).isEqualTo("%");
    }

    @ParameterizedTest(name = "{0} {1} → {2}")
    @CsvSource({
        "anonymous, GET,    401",
        "VIEWER,    GET,    200",
        "UPLOADER,  PUT,    403",
        "VIEWER,    DELETE, 403",
        "ADMIN,     PUT,    200",
        "ADMIN,     DELETE, 204",
    })
    void BR05_whoMayReadAndChangeThresholds(String who, String method, int status) {
        ApiClient client = new ApiClient(port);
        switch (who) {
            case "anonymous" -> client.get("/api/me");
            case "VIEWER" -> client.signIn("vera@acme.test", PASSWORD);
            case "UPLOADER" -> client.signIn("sara@acme.test", PASSWORD);
            default -> client.signIn("admin@acme.test", PASSWORD);
        }

        Response r =
                switch (method) {
                    case "PUT" -> client.put("/api/thresholds/" + avgTemp, body("ABOVE", "1", "2"));
                    case "DELETE" -> client.delete("/api/thresholds/" + avgTemp);
                    default -> client.get("/api/thresholds?templateId=" + climate.id());
                };

        assertThat(r.status()).isEqualTo(status);
    }

    @Test
    void BR05_putAndDeleteNeedTheCsrfToken() {
        ApiClient admin = signedIn("admin@acme.test");

        assertThat(
                        admin.putWithoutCsrf("/api/thresholds/" + avgTemp, body("ABOVE", "1", "2"))
                                .status())
                .isEqualTo(403);
        assertThat(admin.deleteWithoutCsrf("/api/thresholds/" + avgTemp).status()).isEqualTo(403);
    }

    private static BigDecimal bd(String v) {
        return new BigDecimal(v);
    }
}
