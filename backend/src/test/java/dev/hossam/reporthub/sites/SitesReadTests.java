package dev.hossam.reporthub.sites;

import static org.assertj.core.api.Assertions.assertThat;

import dev.hossam.reporthub.ApiClient;
import dev.hossam.reporthub.TestDatabase;
import dev.hossam.reporthub.TestcontainersConfiguration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

/**
 * Read-only {@code GET /api/sites} (F1 decision D-1; F2 D-3, D-8): admins see every site, others
 * only their assigned ones (BR-05), filtered in the query.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class SitesReadTests {

    private static final String PASSWORD = "correct-horse-1";

    @Value("${local.server.port}")
    int port;

    @Autowired JdbcClient jdbc;
    @Autowired PasswordEncoder passwordEncoder;

    private long w1;
    private long w3;

    @BeforeEach
    void sitesAndUsers() {
        TestDatabase.deleteUsersAndSites(jdbc);
        long w2 = site("WH-02", "Warehouse 02", true);
        w1 = site("WH-01", "Warehouse 01", true);
        w3 = site("WH-03", "Warehouse 03", false); // deactivated (BR-08)
        user("admin@acme.test", "ADMIN", List.of());
        user("nour@acme.test", "VIEWER", List.of(w1, w3));
        user("nobody@acme.test", "UPLOADER", List.of());
        assertThat(w2).isPositive();
    }

    private long site(String code, String nameEn, boolean active) {
        return jdbc.sql(
                        "insert into site (code, name_en, name_ar, city, active)"
                                + " values (?, ?, ?, 'Cairo', ?) returning id")
                .params(code, nameEn, "مستودع " + code, active)
                .query(Long.class)
                .single();
    }

    private void user(String email, String role, List<Long> siteIds) {
        long id =
                jdbc.sql(
                                "insert into app_user (email, password_hash, display_name, role,"
                                        + " must_change_password) values (?, ?, ?, ?, false)"
                                        + " returning id")
                        .params(email, passwordEncoder.encode(PASSWORD), email, role)
                        .query(Long.class)
                        .single();
        siteIds.forEach(siteId ->
                jdbc.sql("insert into user_site (user_id, site_id) values (?, ?)")
                        .params(id, siteId)
                        .update());
    }

    private ApiClient signedIn(String email) {
        ApiClient api = new ApiClient(port);
        assertThat(api.signIn(email, PASSWORD).status()).isEqualTo(200);
        return api;
    }

    @Test
    void BR05_adminSeesEverySiteSortedByCode() {
        var response = signedIn("admin@acme.test").get("/api/sites");

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.<List<String>>json("$[*].code"))
                .containsExactly("WH-01", "WH-02", "WH-03");
        Map<String, Object> first = response.json("$[0]");
        assertThat(first)
                .containsEntry("nameEn", "Warehouse 01")
                .containsEntry("nameAr", "مستودع WH-01")
                .containsEntry("city", "Cairo")
                .containsEntry("active", true)
                .containsKey("id");
    }

    @Test
    void BR05_nonAdminSeesOnlyAssignedSites() {
        var response = signedIn("nour@acme.test").get("/api/sites");

        assertThat(response.<List<String>>json("$[*].code")).containsExactly("WH-01", "WH-03");
    }

    @Test
    void BR05_nonAdminWithoutSitesSeesNone() {
        assertThat(signedIn("nobody@acme.test").get("/api/sites").<List<Object>>json("$"))
                .isEmpty();
    }

    /** F2 D-3: pickers ask for active sites; history views keep deactivated ones. */
    @Test
    void BR08_activeFilter() {
        ApiClient nour = signedIn("nour@acme.test");

        assertThat(nour.get("/api/sites?active=true").<List<Integer>>json("$[*].id"))
                .containsExactly((int) w1);
        assertThat(nour.get("/api/sites?active=false").<List<Integer>>json("$[*].id"))
                .containsExactly((int) w3);
    }

    @Test
    void BR05_badActiveValueIs400() {
        var response = signedIn("nour@acme.test").get("/api/sites?active=maybe");

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.<String>json("$.code")).isEqualTo("VALIDATION_FAILED");
    }
}
