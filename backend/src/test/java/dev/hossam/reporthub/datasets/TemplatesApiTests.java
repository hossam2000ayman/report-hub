package dev.hossam.reporthub.datasets;

import static org.assertj.core.api.Assertions.assertThat;

import dev.hossam.reporthub.ApiClient;
import dev.hossam.reporthub.TestDatabase;
import dev.hossam.reporthub.TestcontainersConfiguration;
import dev.hossam.reporthub.datasets.application.TemplateKpisChanged;
import dev.hossam.reporthub.datasets.application.TemplateLocks;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/** Spec F3 §2 (US-04, BR-05, BR-09, BR-11, D-2, D-4, D-5, D-6, D-8) on the real server. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import({TestcontainersConfiguration.class, TemplatesApiTests.EventRecorder.class})
class TemplatesApiTests {

    private static final String PASSWORD = "correct-horse-1";

    /** Collects KPI-change events (published in the server's request thread). */
    @TestConfiguration(proxyBeanMethods = false)
    static class EventRecorder {
        static final List<TemplateKpisChanged> EVENTS = new CopyOnWriteArrayList<>();

        @Bean
        Object kpiEventListener() {
            return new Object() {
                @EventListener
                void on(TemplateKpisChanged event) {
                    EVENTS.add(event);
                }
            };
        }
    }

    @Value("${local.server.port}")
    int port;

    @Autowired JdbcClient jdbc;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired JsonMapper json;
    @Autowired TemplateLocks templateLocks;
    @Autowired TransactionTemplate tx;

    private ApiClient admin;
    private ApiClient viewer;
    private long w1;
    private long w2;
    private long w9;

    @BeforeEach
    void data() {
        TestDatabase.deleteUsersAndSites(jdbc); // templates too
        w1 = site("WH-01", true);
        w2 = site("WH-02", true);
        w9 = site("WH-09", false);
        user("admin@acme.test", "ADMIN", List.of());
        user("viewer@acme.test", "VIEWER", List.of(w1));
        admin = signedIn("admin@acme.test");
        viewer = signedIn("viewer@acme.test");
        EventRecorder.EVENTS.clear();
    }

    private long site(String code, boolean active) {
        return jdbc.sql(
                        "insert into site (code, name_en, name_ar, active) values (?, ?, ?, ?) returning id")
                .params(code, code, code, active)
                .query(Long.class)
                .single();
    }

    private void user(String email, String role, List<Long> sites) {
        long id =
                jdbc.sql(
                                "insert into app_user (email, password_hash, display_name, role,"
                                        + " must_change_password) values (?, ?, ?, ?, false) returning id")
                        .params(email, passwordEncoder.encode(PASSWORD), email, role)
                        .query(Long.class)
                        .single();
        sites.forEach(s -> jdbc.sql("insert into user_site values (?, ?)").params(id, s).update());
    }

    private ApiClient signedIn(String email) {
        ApiClient api = new ApiClient(port);
        assertThat(api.signIn(email, PASSWORD).status()).isEqualTo(200);
        return api;
    }

    // ---- request bodies -------------------------------------------------------------------

    private static Map<String, Object> column(
            Long id, String key, String en, String ar, String type) {
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("id", id);
        c.put("key", key);
        c.put("headerEn", en);
        c.put("headerAr", ar);
        c.put("type", type);
        c.put("required", true);
        if (type.equals("NUMBER")) {
            c.put("unit", "°C");
            c.put("min", -30);
            c.put("max", 70);
        }
        return c;
    }

    private static Map<String, Object> kpi(
            Long id, String code, String aggregation, String columnKey) {
        Map<String, Object> k = new LinkedHashMap<>();
        k.put("id", id);
        k.put("code", code);
        k.put("nameEn", "KPI " + code);
        k.put("nameAr", "مؤشر " + code);
        k.put("aggregation", aggregation);
        k.put("columnKey", columnKey);
        if (aggregation.equals("PCT_OUTSIDE")) {
            k.put("rowLimitOp", "GT");
            k.put("rowLimitValue", 30);
        }
        return k;
    }

    private String body(
            String name,
            List<Map<String, Object>> columns,
            List<Map<String, Object>> kpis,
            List<Long> sites) {
        return json.writeValueAsString(
                Map.of(
                        "nameEn",
                        name,
                        "nameAr",
                        name + " ع",
                        "columns",
                        columns,
                        "kpis",
                        kpis,
                        "siteIds",
                        sites));
    }

    private String climate(List<Long> sites) {
        return body(
                "Climate",
                List.of(
                        column(null, "reading_date", "Date", "التاريخ", "DATE"),
                        column(
                                null,
                                "temperature_c",
                                "Temperature (°C)",
                                "درجة الحرارة",
                                "NUMBER")),
                List.of(
                        kpi(null, "avg_temp", "AVG", "temperature_c"),
                        kpi(null, "pct_hot", "PCT_OUTSIDE", "temperature_c")),
                sites);
    }

    private long createClimate() {
        var created = admin.post("/api/templates", climate(List.of(w1, w2)));
        assertThat(created.status()).isEqualTo(201);
        return created.<Integer>json("$.id").longValue();
    }

    /** The stored template as an update body (ids included), with edits applied by the caller. */
    @SuppressWarnings("unchecked")
    private Map<String, Object> current(long id) {
        Map<String, Object> t = json.readValue(admin.get("/api/templates/" + id).body(), Map.class);
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("nameEn", t.get("nameEn"));
        input.put("nameAr", t.get("nameAr"));
        input.put("columns", new ArrayList<>((List<Object>) t.get("columns")));
        input.put("kpis", new ArrayList<>((List<Object>) t.get("kpis")));
        input.put("siteIds", t.get("siteIds"));
        return input;
    }

    private int count(String sql, Object... params) {
        return jdbc.sql(sql).params(params).query(Integer.class).single();
    }

    // ---- tests ------------------------------------------------------------------------------

    @Test
    void US04_createAndGetRoundTrip_auditedTEMPLATE_CREATED() {
        var created = admin.post("/api/templates", climate(List.of(w1, w2)));

        assertThat(created.status()).isEqualTo(201);
        long id = created.<Integer>json("$.id").longValue();
        assertThat(created.headers().getFirst(HttpHeaders.LOCATION))
                .endsWith("/api/templates/" + id);
        var got = admin.get("/api/templates/" + id);
        assertThat(got.<List<String>>json("$.columns[*].key"))
                .containsExactly("reading_date", "temperature_c");
        assertThat(got.<List<String>>json("$.kpis[*].code")).containsExactly("avg_temp", "pct_hot");
        assertThat(got.<Boolean>json("$.locked")).isFalse();
        assertThat(got.<Integer>json("$.columnCount")).isEqualTo(2);
        assertThat(count("select count(*) from audit_log where action = 'TEMPLATE_CREATED'"))
                .isEqualTo(1);
    }

    @Test
    void US04_invalidDefinitionListsEveryProblemWithItsPath() {
        String bad =
                body(
                        "Bad",
                        List.of(
                                column(null, "temp", "Temp", "حرارة", "TEXT"),
                                column(null, "temp", "Other", "آخر", "TEXT")),
                        List.of(kpi(null, "avg", "AVG", "temp")),
                        List.of());

        var response = admin.post("/api/templates", bad);

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.<List<String>>json("$.errors[*].column"))
                .containsExactlyInAnyOrder("columns[1].key", "kpis[0].columnKey");
        assertThat(count("select count(*) from dataset_template")).isZero();
    }

    @Test
    void D8_duplicateNameAnyCaseIs409() {
        createClimate();

        var again =
                admin.post(
                        "/api/templates", climate(List.of()).replace("\"Climate\"", "\"CLIMATE\""));

        assertThat(again.status()).isEqualTo(409);
        assertThat(again.<String>json("$.code")).isEqualTo("DUPLICATE");
    }

    @Test
    void BR13_unknownOrInactiveSiteIs400() {
        var response = admin.post("/api/templates", climate(List.of(w1, w9)));

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.<String>json("$.errors[0].code")).isEqualTo("UNKNOWN_OR_INACTIVE_SITE");
    }

    @Test
    @SuppressWarnings("unchecked")
    void US04_updateRemovesMissingItemsAndAddsNewOnes() {
        long id = createClimate();
        Map<String, Object> input = current(id);
        List<Object> kpis = (List<Object>) input.get("kpis");
        kpis.removeLast(); // drop pct_hot
        ((List<Object>) input.get("columns"))
                .add(column(null, "humidity_pct", "Humidity", "الرطوبة", "NUMBER"));
        kpis.add(kpi(null, "avg_hum", "AVG", "humidity_pct"));

        var update = admin.put("/api/templates/" + id, json.writeValueAsString(input));

        assertThat(update.status()).isEqualTo(200);
        assertThat(update.<List<String>>json("$.columns[*].key"))
                .containsExactly("reading_date", "temperature_c", "humidity_pct");
        assertThat(update.<List<String>>json("$.kpis[*].code"))
                .containsExactly("avg_temp", "avg_hum");
        String details =
                jdbc.sql("select details::text from audit_log where action = 'TEMPLATE_UPDATED'")
                        .query(String.class)
                        .single();
        assertThat(details).contains("columnsAdded").contains("kpisRemoved").contains("pct_hot");
    }

    @Test
    @SuppressWarnings("unchecked")
    void US04_idFromAnotherTemplateIs400() {
        long climate = createClimate();
        long other =
                admin.post(
                                "/api/templates",
                                body(
                                        "Sales",
                                        List.of(
                                                column(
                                                        null, "amount", "Amount", "المبلغ",
                                                        "NUMBER")),
                                        List.of(),
                                        List.of()))
                        .<Integer>json("$.id")
                        .longValue();
        Map<String, Object> input = current(climate);
        Object foreignColumnId =
                ((Map<String, Object>) ((List<Object>) current(other).get("columns")).getFirst())
                        .get("id");
        ((Map<String, Object>) ((List<Object>) input.get("columns")).getFirst())
                .put("id", foreignColumnId);

        var response = admin.put("/api/templates/" + climate, json.writeValueAsString(input));

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.<String>json("$.errors[0].code")).isEqualTo("UNKNOWN_ID");
    }

    @Test
    @SuppressWarnings("unchecked")
    void BR11_lockedTemplateColumnChangeIs409_nothingSaved() {
        long id = createClimate();
        tx.executeWithoutResult(s -> templateLocks.lockForUpload(id)); // as the first upload does
        Map<String, Object> input = current(id);
        ((Map<String, Object>) ((List<Object>) input.get("columns")).get(1)).put("type", "TEXT");
        ((Map<String, Object>) ((List<Object>) input.get("columns")).get(1)).remove("min");
        ((Map<String, Object>) ((List<Object>) input.get("columns")).get(1)).remove("max");
        ((List<Object>) input.get("kpis")).clear();

        var response = admin.put("/api/templates/" + id, json.writeValueAsString(input));

        assertThat(response.status()).isEqualTo(409);
        assertThat(response.<String>json("$.code")).isEqualTo("TEMPLATE_LOCKED");
        assertThat(response.<List<String>>json("$.errors[*].column"))
                .containsExactly("columns[1].type");
        assertThat(admin.get("/api/templates/" + id).<String>json("$.columns[1].type"))
                .isEqualTo("NUMBER");
    }

    @Test
    @SuppressWarnings("unchecked")
    void BR11_lockedTemplateLabelsKpisAndSitesEditable_recalculationEventPublished() {
        long id = createClimate();
        tx.executeWithoutResult(s -> templateLocks.lockForUpload(id));
        Map<String, Object> input = current(id);
        Map<String, Object> temp =
                (Map<String, Object>) ((List<Object>) input.get("columns")).get(1);
        temp.put("headerEn", "Temperature in °C");
        temp.put("max", 60);
        List<Object> kpis = (List<Object>) input.get("kpis");
        ((Map<String, Object>) kpis.getFirst()).put("nameEn", "Average temperature"); // label only
        ((Map<String, Object>) kpis.getLast()).put("rowLimitValue", 32); // value changes
        kpis.add(kpi(null, "max_temp", "MAX", "temperature_c")); // new
        input.put("siteIds", List.of(w1));

        var response = admin.put("/api/templates/" + id, json.writeValueAsString(input));

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.<Boolean>json("$.locked")).isTrue();
        assertThat(EventRecorder.EVENTS)
                .singleElement()
                .satisfies(event -> {
                    assertThat(event.templateId()).isEqualTo(id);
                    assertThat(event.recalculateKpiIds())
                            .hasSize(2); // pct_hot (new limit) + max_temp (new)
                });
    }

    @Test
    void BR09_updateWithoutChangesWritesNoAudit() {
        long id = createClimate();

        admin.put("/api/templates/" + id, json.writeValueAsString(current(id)));

        assertThat(count("select count(*) from audit_log where action = 'TEMPLATE_UPDATED'"))
                .isZero();
    }

    /**
     * D-6: while an upload holds the template lock, a template change waits for it, then sees the
     * template locked and is refused, instead of slipping in between.
     */
    @Test
    @SuppressWarnings("unchecked")
    void BR11_lockForUploadAndUpdateAreSerialized() throws Exception {
        long id = createClimate();
        Map<String, Object> input = current(id);
        ((List<Object>) input.get("columns")).add(column(null, "extra", "Extra", "إضافي", "TEXT"));
        String change = json.writeValueAsString(input);
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);

        CompletableFuture<Void> upload =
                CompletableFuture.runAsync(() ->
                        tx.executeWithoutResult(s -> {
                            templateLocks.lockForUpload(id);
                            locked.countDown();
                            await(release);
                        }));
        assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
        CompletableFuture<ApiClient.Response> update =
                CompletableFuture.supplyAsync(() -> admin.put("/api/templates/" + id, change));
        waitUntilOneQueryWaitsForALock();
        assertThat(update).isNotDone();

        release.countDown();
        upload.get(10, TimeUnit.SECONDS);

        assertThat(update.get(10, TimeUnit.SECONDS).status()).isEqualTo(409); // locked meanwhile
    }

    private void waitUntilOneQueryWaitsForALock() throws InterruptedException {
        for (int i = 0; i < 200; i++) {
            if (count("select count(*) from pg_stat_activity where wait_event_type = 'Lock'") > 0) {
                return;
            }
            TimeUnit.MILLISECONDS.sleep(25); // polling a condition, not guessing a duration
        }
        throw new AssertionError("the template update never waited for the lock");
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    @Test
    void BR05_siteIdsFilteredForNonAdmins() {
        long id = createClimate();

        assertThat(viewer.get("/api/templates/" + id).<List<Integer>>json("$.siteIds"))
                .containsExactly((int) w1);
        assertThat(viewer.get("/api/templates").<List<Integer>>json("$[0].siteIds"))
                .containsExactly((int) w1);
        assertThat(admin.get("/api/templates/" + id).<List<Integer>>json("$.siteIds")).hasSize(2);
    }

    @Test
    void US04_unknownTemplateIs404AndViewerCantChange() {
        assertThat(admin.get("/api/templates/999999").status()).isEqualTo(404);
        assertThat(viewer.post("/api/templates", climate(List.of())).status()).isEqualTo(403);
    }
}
