package dev.hossam.reporthub.ingestion;

import static org.assertj.core.api.Assertions.assertThat;

import dev.hossam.reporthub.ApiClient;
import dev.hossam.reporthub.ApiClient.Response;
import dev.hossam.reporthub.TestDatabase;
import dev.hossam.reporthub.TestcontainersConfiguration;
import dev.hossam.reporthub.datasets.application.TemplateAdminService;
import dev.hossam.reporthub.datasets.application.TemplateAdminService.TemplateInput;
import dev.hossam.reporthub.datasets.domain.TemplateFixtures;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

/** US-08 list and history, BR-05 visibility, spec F4 D-11 (404 when not visible). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class UploadHistoryTests {

    private static final String PASSWORD = "correct-horse-1";

    @Value("${local.server.port}")
    int port;

    @Autowired JdbcClient jdbc;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired TemplateAdminService templateAdmin;

    private long wh3;
    private long wh5;
    private long template;
    private long saraId;
    private long adminId;

    @BeforeEach
    void data() {
        TestDatabase.deleteUsersAndSites(jdbc);
        wh3 = site("WH-03");
        wh5 = site("WH-05");
        adminId = user("admin@acme.test", "Admin", "ADMIN", List.of());
        saraId = user("sara@acme.test", "Sara", "UPLOADER", List.of(wh3));
        user("vera@acme.test", "Vera", "VIEWER", List.of(wh3));
        template =
                templateAdmin
                        .create(
                                adminId,
                                new TemplateInput(
                                        "Climate",
                                        "المناخ",
                                        List.of(
                                                TemplateFixtures.date(),
                                                TemplateFixtures.temperature(),
                                                TemplateFixtures.humidity()),
                                        List.of(TemplateFixtures.avgTemp()),
                                        Set.of(wh3, wh5)))
                        .id();
    }

    private long site(String code) {
        return jdbc.sql(
                        "insert into site (code, name_en, name_ar, active) values (?, ?, ?, true) returning id")
                .params(code, code, code)
                .query(Long.class)
                .single();
    }

    private long user(String email, String name, String role, List<Long> sites) {
        long id =
                jdbc.sql(
                                "insert into app_user (email, password_hash, display_name, role, must_change_password)"
                                        + " values (?, ?, ?, ?, false) returning id")
                        .params(email, passwordEncoder.encode(PASSWORD), name, role)
                        .query(Long.class)
                        .single();
        sites.forEach(s -> jdbc.sql("insert into user_site values (?, ?)").params(id, s).update());
        return id;
    }

    private long upload(
            long site, YearMonth month, int version, String status, long by, String at) {
        return jdbc.sql(
                        "insert into upload (site_id, template_id, period_month, version, status, file_name, file_size,"
                                + " row_count, uploaded_by, uploaded_at) values (?, ?, ?, ?, ?, ?, 1000, 30, ?, ?) returning id")
                .params(
                        site,
                        template,
                        Date.valueOf(month.atDay(1)),
                        version,
                        status,
                        "v" + version + ".xlsx",
                        by,
                        Timestamp.from(Instant.parse(at)))
                .query(Long.class)
                .single();
    }

    private ApiClient signedIn(String email) {
        ApiClient client = new ApiClient(port);
        assertThat(client.signIn(email, PASSWORD).status()).isEqualTo(200);
        return client;
    }

    @Test
    void US08_historyNewestFirst() {
        YearMonth oct = YearMonth.of(2026, 10);
        long v1 = upload(wh3, oct, 1, "SUPERSEDED", saraId, "2026-11-01T08:00:00Z");
        upload(wh3, oct, 2, "SUPERSEDED", adminId, "2026-11-02T08:00:00Z");
        upload(wh3, oct, 3, "ACTIVE", saraId, "2026-11-03T14:20:00Z");
        upload(
                wh3,
                YearMonth.of(2026, 9),
                1,
                "ACTIVE",
                saraId,
                "2026-10-01T08:00:00Z"); // another month

        Response r = signedIn("sara@acme.test").get("/api/uploads/" + v1 + "/history");

        assertThat(r.status()).isEqualTo(200);
        List<Integer> versions = r.json("$[*].version");
        assertThat(versions).containsExactly(3, 2, 1);
        List<String> names = r.json("$[*].uploadedBy");
        assertThat(names).containsExactly("Sara", "Admin", "Sara");
        List<String> statuses = r.json("$[*].status");
        assertThat(statuses).containsExactly("ACTIVE", "SUPERSEDED", "SUPERSEDED");
        assertThat((String) r.json("$[0].uploadedAt")).isEqualTo("2026-11-03T14:20:00Z");
        assertThat((String) r.json("$[0].month")).isEqualTo("2026-10");
    }

    @Test
    void BR05_listAndHistoryFilteredBySite() {
        YearMonth oct = YearMonth.of(2026, 10);
        long mine = upload(wh3, oct, 1, "ACTIVE", saraId, "2026-11-01T08:00:00Z");
        long other = upload(wh5, oct, 1, "ACTIVE", adminId, "2026-11-02T08:00:00Z");

        ApiClient sara = signedIn("sara@acme.test");
        List<Integer> ids = sara.get("/api/uploads").json("$.items[*].id");
        assertThat(ids).containsExactly((int) mine);
        // asking for another site's uploads gives an empty list, not someone else's data
        assertThat((Integer) sara.get("/api/uploads?siteId=" + wh5).json("$.totalItems")).isZero();
        // D-11: an upload on another site looks exactly like a missing one
        Response hidden = sara.get("/api/uploads/" + other + "/history");
        Response missing = sara.get("/api/uploads/999999/history");
        assertThat(hidden.status()).isEqualTo(404);
        assertThat(missing.status()).isEqualTo(404);
        assertThat((String) hidden.json("$.detail")).isEqualTo(missing.json("$.detail"));

        ApiClient vera = signedIn("vera@acme.test"); // viewers read their sites too
        assertThat((Integer) vera.get("/api/uploads").json("$.totalItems")).isEqualTo(1);
        assertThat(vera.get("/api/uploads/" + mine + "/history").status()).isEqualTo(200);

        assertThat((Integer) signedIn("admin@acme.test").get("/api/uploads").json("$.totalItems"))
                .isEqualTo(2);
    }

    @Test
    void US08_listOnlyActiveWithFiltersPagingAndSort() {
        for (int m = 1; m <= 5; m++) {
            YearMonth month = YearMonth.of(2026, m);
            upload(wh3, month, 1, "SUPERSEDED", saraId, "2026-0" + m + "-10T08:00:00Z");
            upload(wh3, month, 2, "ACTIVE", saraId, "2026-0" + m + "-11T08:00:00Z");
        }
        ApiClient sara = signedIn("sara@acme.test");

        Response first = sara.get("/api/uploads?size=2");
        assertThat((Integer) first.json("$.totalItems"))
                .isEqualTo(5); // superseded versions aren't listed
        List<String> newest = first.json("$.items[*].month");
        assertThat(newest).containsExactly("2026-05", "2026-04"); // default: uploadedAt desc
        List<String> page2 = sara.get("/api/uploads?size=2&page=2").json("$.items[*].month");
        assertThat(page2).containsExactly("2026-01");
        List<String> byMonth =
                sara.get("/api/uploads?sort=month,asc&size=3").json("$.items[*].month");
        assertThat(byMonth).containsExactly("2026-01", "2026-02", "2026-03");

        Response one =
                sara.get(
                        "/api/uploads?siteId="
                                + wh3
                                + "&templateId="
                                + template
                                + "&month=2026-03");
        assertThat((Integer) one.json("$.totalItems")).isEqualTo(1);
        assertThat((Integer) one.json("$.items[0].version")).isEqualTo(2);
        assertThat((String) one.json("$.items[0].fileName")).isEqualTo("v2.xlsx");
    }

    @Test
    void US08_badParametersAre400_anonymousIs401() {
        ApiClient sara = signedIn("sara@acme.test");
        assertThat((String) sara.get("/api/uploads?sort=password").json("$.errors[0].code"))
                .isEqualTo("UNKNOWN_SORT");
        assertThat((String) sara.get("/api/uploads?month=2026-13").json("$.errors[0].code"))
                .isEqualTo("INVALID");
        assertThat(sara.get("/api/uploads?size=101").status()).isEqualTo(400);
        assertThat(sara.get("/api/uploads?siteId=abc").status()).isEqualTo(400);
        assertThat(new ApiClient(port).get("/api/uploads").status()).isEqualTo(401);
        assertThat(new ApiClient(port).get("/api/uploads/1/history").status()).isEqualTo(401);
    }
}
