package dev.hossam.reporthub.sites;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.hossam.reporthub.ApiClient;
import dev.hossam.reporthub.TestDatabase;
import dev.hossam.reporthub.TestcontainersConfiguration;
import dev.hossam.reporthub.shared.error.ApiException;
import dev.hossam.reporthub.sites.application.SiteQueries;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

/** Spec F2 §2 "Sites" (US-03, BR-08, BR-09 extended by D-6). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class SitesAdminTests {

    private static final String PASSWORD = "correct-horse-1";

    @Value("${local.server.port}")
    int port;

    @Autowired JdbcClient jdbc;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired SiteQueries siteQueries;

    private long adminId;
    private ApiClient admin;

    @BeforeEach
    void anAdmin() {
        TestDatabase.deleteUsersAndSites(jdbc);
        adminId =
                jdbc.sql(
                                "insert into app_user (email, password_hash, display_name, role,"
                                        + " must_change_password) values ('admin@acme.test', ?,"
                                        + " 'Admin', 'ADMIN', false) returning id")
                        .param(passwordEncoder.encode(PASSWORD))
                        .query(Long.class)
                        .single();
        admin = new ApiClient(port);
        assertThat(admin.signIn("admin@acme.test", PASSWORD).status()).isEqualTo(200);
    }

    private static String body(String code, String nameEn, boolean active) {
        return """
        {"code":"%s","nameEn":"%s","nameAr":"مستودع","city":"Giza","active":%s}
        """
                .formatted(code, nameEn, active);
    }

    private long create(String code) {
        var created = admin.post("/api/sites", body(code, "Warehouse " + code, true));
        assertThat(created.status()).isEqualTo(201);
        return created.<Integer>json("$.id").longValue();
    }

    private List<Map<String, Object>> audit(String action) {
        return jdbc.sql(
                        "select actor_id, entity_id, details::text as details from audit_log"
                                + " where action = ? order by id")
                .param(action)
                .query()
                .listOfRows();
    }

    @Test
    void US03_adminCreatesSite_auditedSITE_CREATED() {
        var response = admin.post("/api/sites", body(" wh-14 ", "Warehouse 14", true));

        assertThat(response.status()).isEqualTo(201);
        long id = response.<Integer>json("$.id").longValue();
        assertThat(response.headers().getFirst(HttpHeaders.LOCATION)).endsWith("/api/sites/" + id);
        assertThat(response.<String>json("$.code")).isEqualTo("WH-14"); // normalised (D-1)
        assertThat(response.<Boolean>json("$.active")).isTrue();
        assertThat(audit("SITE_CREATED"))
                .singleElement()
                .satisfies(row -> {
                    assertThat(row)
                            .containsEntry("actor_id", adminId)
                            .containsEntry("entity_id", id);
                    assertThat((String) row.get("details")).contains("WH-14");
                });
    }

    @Test
    void US03_duplicateCodeAnyCaseIs409() {
        create("WH-03");

        var again = admin.post("/api/sites", body("wh-03", "Another", true));

        assertThat(again.status()).isEqualTo(409);
        assertThat(again.<String>json("$.code")).isEqualTo("DUPLICATE");
    }

    @Test
    void US03_updateAuditsOldAndNewValues() {
        long id = create("WH-03");

        var update = admin.put("/api/sites/" + id, body("WH-03", "Warehouse 03 (North)", true));

        assertThat(update.status()).isEqualTo(200);
        assertThat(update.<String>json("$.nameEn")).isEqualTo("Warehouse 03 (North)");
        assertThat((String) audit("SITE_UPDATED").getFirst().get("details"))
                .contains("Warehouse WH-03")
                .contains("Warehouse 03 (North)");
    }

    @Test
    void BR09_updateWithoutChangesWritesNoAudit() {
        long id = create("WH-03");

        admin.put("/api/sites/" + id, body("WH-03", "Warehouse WH-03", true));

        assertThat(audit("SITE_UPDATED")).isEmpty();
    }

    @Test
    void US03_codeChangeToAnotherSitesCodeIs409() {
        create("WH-01");
        long second = create("WH-02");

        var clash = admin.put("/api/sites/" + second, body("wh-01", "x", true));

        assertThat(clash.status()).isEqualTo(409);
    }

    @Test
    void US03_unknownSiteIs404() {
        assertThat(admin.put("/api/sites/999999", body("WH-99", "x", true)).status())
                .isEqualTo(404);
    }

    @Test
    void BR08_deactivatedSiteKeepsHistoryAndRefusesUploads() {
        long id = create("WH-07");

        var update = admin.put("/api/sites/" + id, body("WH-07", "Warehouse WH-07", false));

        assertThat(update.<Boolean>json("$.active")).isFalse();
        assertThat(
                        jdbc.sql("select count(*) from site where id = ?")
                                .param(id)
                                .query(Integer.class)
                                .single())
                .isEqualTo(1); // never deleted
        assertThatThrownBy(() -> siteQueries.requireActive(id))
                .isInstanceOfSatisfying(
                        ApiException.class,
                        e -> assertThat(e.code().name()).isEqualTo("SITE_INACTIVE"));
        assertThat(admin.get("/api/sites?active=false").<List<Integer>>json("$[*].id"))
                .containsExactly((int) id);
    }

    @Test
    void BR08_reactivatedSiteTakesUploadsAgain() {
        long id = create("WH-07");
        admin.put("/api/sites/" + id, body("WH-07", "Warehouse WH-07", false));

        admin.put("/api/sites/" + id, body("WH-07", "Warehouse WH-07", true));

        siteQueries.requireActive(id); // no exception
    }

    @Test
    void BR08_requireActiveOnUnknownSiteIs404() {
        assertThatThrownBy(() -> siteQueries.requireActive(999_999L))
                .isInstanceOfSatisfying(
                        ApiException.class,
                        e -> assertThat(e.code().name()).isEqualTo("NOT_FOUND"));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
        "bad code,    W_1,   Warehouse, code,   INVALID_CODE",
        "blank name,  WH-01, ' ',       nameEn, REQUIRED",
    })
    void US03_invalidFieldsAre400(
            String name, String code, String nameEn, String field, String error) {
        var response = admin.post("/api/sites", body(code, nameEn, true));

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.<String>json("$.code")).isEqualTo("VALIDATION_FAILED");
        assertThat(response.<String>json("$.errors[0].column")).isEqualTo(field);
        assertThat(response.<String>json("$.errors[0].code")).isEqualTo(error);
    }

    /** V4 (D-2): the database refuses a bad code even when the application is bypassed. */
    @Test
    void D2_databaseRejectsLowerCaseCode() {
        assertThatThrownBy(() ->
                        jdbc.sql(
                                        "insert into site (code, name_en, name_ar)"
                                                + " values ('wh-01', 'x', 'x')")
                                .update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
