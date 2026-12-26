package dev.hossam.reporthub.demo;

import static org.assertj.core.api.Assertions.assertThat;

import dev.hossam.reporthub.ApiClient;
import dev.hossam.reporthub.ApiClient.Response;
import dev.hossam.reporthub.TestcontainersConfiguration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

/**
 * H3 / NFR-06 on its own database (own context: 1 reading a day): the sign-in banner's data, what
 * demo visitors may not do, and the nightly reset back to the seed.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "reporthub.demo.password=demo-password-456",
            "reporthub.demo.admin-password=admin-secret-789",
            "reporthub.demo.readings-per-day=1"
        })
@ActiveProfiles({"test", "demo"})
@Import(TestcontainersConfiguration.class)
class DemoModeTests {

    private static final String PASSWORD = "demo-password-456";

    @Value("${local.server.port}")
    int port;

    @Autowired JdbcClient jdbc;
    @Autowired DemoReset reset;
    @Autowired dev.hossam.reporthub.identity.application.DemoAccounts accounts;

    private static final String ADMIN_PASSWORD = "admin-secret-789";

    private ApiClient signedIn(String email) {
        ApiClient client = new ApiClient(port);
        String password = email.equals(DemoSeeder.ADMIN_EMAIL) ? ADMIN_PASSWORD : PASSWORD;
        assertThat(client.signIn(email, password).status()).isEqualTo(200);
        return client;
    }

    private long count(String sql) {
        return jdbc.sql(sql).query(Long.class).single();
    }

    @Test
    void NFR06_bannerDataIsPublic() {
        ApiClient anonymous = new ApiClient(port);

        Response r = anonymous.get("/api/demo");

        assertThat(r.status()).isEqualTo(200);
        List<String> emails = r.json("$.accounts[*].email");
        // the admin is never offered: its password is a separate secret (security review H3)
        assertThat(emails).containsExactly(DemoSeeder.UPLOADER_EMAIL, DemoSeeder.VIEWER_EMAIL);
        assertThat(r.body()).doesNotContain(ADMIN_PASSWORD);
        assertThat(new ApiClient(port).signIn(DemoSeeder.ADMIN_EMAIL, PASSWORD).status())
                .isEqualTo(401); // the public password doesn't open the admin
        assertThat((String) r.json("$.password")).isEqualTo(PASSWORD);
        assertThat((String) r.json("$.resetsAt")).isEqualTo("03:00");
        assertThat((String) r.json("$.timezone")).isEqualTo("Africa/Cairo");
    }

    @Test
    void NFR06_demoVisitorsCantChangePasswordsOrAccounts() {
        ApiClient viewer = signedIn(DemoSeeder.VIEWER_EMAIL);
        Response own =
                viewer.put(
                        "/api/me/password",
                        "{\"currentPassword\":\""
                                + PASSWORD
                                + "\",\"newPassword\":\"another-one-123\"}");
        assertThat(own.status()).isEqualTo(403);
        assertThat((String) own.json("$.code")).isEqualTo("DEMO_RESTRICTED");

        ApiClient admin = signedIn(DemoSeeder.ADMIN_EMAIL);
        long viewerId =
                jdbc.sql("select id from app_user where email = ?")
                        .param(DemoSeeder.VIEWER_EMAIL)
                        .query(Long.class)
                        .single();
        assertThat(
                        admin.post(
                                        "/api/users/" + viewerId + "/reset-password",
                                        "{\"temporaryPassword\":\"temporary-123\"}")
                                .status())
                .isEqualTo(403);
        assertThat(
                        admin.put(
                                        "/api/users/" + viewerId,
                                        "{\"displayName\":\"x\",\"role\":\"VIEWER\",\"active\":false,\"siteIds\":[]}")
                                .status())
                .isEqualTo(403);
        Response newAdmin =
                admin.post(
                        "/api/users",
                        "{\"email\":\"boss@acme.test\",\"displayName\":\"Boss\",\"role\":\"ADMIN\","
                                + "\"temporaryPassword\":\"temporary-123\",\"siteIds\":[]}");
        assertThat(newAdmin.status()).isEqualTo(403);
        assertThat((String) newAdmin.json("$.code")).isEqualTo("DEMO_RESTRICTED");
        // everything else of the demo still works, e.g. a new viewer
        Response newViewer =
                admin.post(
                        "/api/users",
                        "{\"email\":\"guest@acme.test\",\"displayName\":\"Guest\",\"role\":\"VIEWER\","
                                + "\"temporaryPassword\":\"temporary-123\",\"siteIds\":[]}");
        assertThat(newViewer.status()).isEqualTo(201);
        assertThat(count("select count(*) from app_user where role = 'ADMIN'")).isEqualTo(1);
    }

    @Test
    void NFR06_nightlyResetBringsBackTheSeed() {
        jdbc.sql(
                        "insert into site (code, name_en, name_ar, active) values ('XX-99', 'x', 'x', true)")
                .update();
        jdbc.sql("update company_settings set name_en = 'Changed' where id = 1").update();
        long uploadsBefore = count("select count(*) from upload");

        reset.resetNow();

        assertThat(count("select count(*) from site")).isEqualTo(18);
        assertThat(count("select count(*) from site where code = 'XX-99'")).isZero();
        assertThat(
                        jdbc.sql("select name_en from company_settings where id = 1")
                                .query(String.class)
                                .single())
                .isEqualTo("Acme Facilities");
        assertThat(count("select count(*) from upload")).isEqualTo(uploadsBefore);
        assertThat(count("select count(*) from audit_log where action = 'DEMO_RESET'"))
                .isEqualTo(1);
        signedIn(DemoSeeder.UPLOADER_EMAIL); // the demo accounts work again
    }

    /** D4: a host that sleeps misses 03:00, so an old demo is reset when it wakes up. */
    @Test
    void NFR06_startUpResetsADemoSeededMoreThanADayAgo() {
        addSite("XX-98");
        jdbc.sql("update audit_log set at = at - interval '25 hours'").update();

        reset.resetIfStale();

        assertThat(count("select count(*) from site where code = 'XX-98'")).isZero();
        assertThat(count("select count(*) from site")).isEqualTo(18);
        assertThat(count("select count(*) from audit_log where action = 'DEMO_RESET'"))
                .isEqualTo(1);
    }

    @Test
    void NFR06_startUpKeepsARecentDemo() {
        addSite("XX-97");

        reset.resetIfStale();

        assertThat(count("select count(*) from site where code = 'XX-97'")).isEqualTo(1);
        jdbc.sql("delete from site where code = 'XX-97'").update();
    }

    @Test
    void NFR06_startUpResetRunsBeforeVisitorsGetIn() {
        assertThat(reset.isRunning()).isTrue();
        assertThat(reset.getPhase())
                .isLessThan(WebServerApplicationContext.START_STOP_LIFECYCLE_PHASE);
    }

    private void addSite(String code) {
        jdbc.sql("insert into site (code, name_en, name_ar, active) values (?, 'x', 'x', true)")
                .param(code)
                .update();
    }

    /**
     * Security review H3: the rule sits in the services, so URL spellings and JSON tricks can't
     * skip it.
     */
    @Test
    void NFR06_restrictionsHoldWhateverTheSpelling() {
        ApiClient viewer = signedIn(DemoSeeder.VIEWER_EMAIL);
        String body =
                "{\"currentPassword\":\"" + PASSWORD + "\",\"newPassword\":\"another-one-123\"}";
        for (String path :
                List.of("/api/me/password/", "/api/me/%70assword", "/api/me//password")) {
            Response r = viewer.put(path, body);
            assertThat(r.status()).as(path).isIn(400, 403, 404);
        }
        // whatever happened above, the password still works
        signedIn(DemoSeeder.VIEWER_EMAIL);

        ApiClient admin = signedIn(DemoSeeder.ADMIN_EMAIL);
        Response numeric =
                admin.post(
                        "/api/users",
                        "{\"email\":\"n@acme.test\",\"displayName\":\"N\",\"role\":0,"
                                + "\"temporaryPassword\":\"temporary-123\",\"siteIds\":[]}");
        assertThat(numeric.status()).isIn(400, 403);
        assertThat(count("select count(*) from app_user where role = 'ADMIN'")).isEqualTo(1);
    }

    @Test
    void NFR06_adminPasswordAlwaysMatchesTheConfiguration() {
        accounts.create("old-admin@demo.test", "Old", "ADMIN", java.util.Set.of(), PASSWORD);

        // an account still on the public password gets the configured secret
        assertThat(accounts.alignPassword("old-admin@demo.test", "brand-new-secret-1")).isTrue();
        assertThat(new ApiClient(port).signIn("old-admin@demo.test", PASSWORD).status())
                .isEqualTo(401);
        assertThat(new ApiClient(port).signIn("old-admin@demo.test", "brand-new-secret-1").status())
                .isEqualTo(200);
        ApiClient signedInAdmin = new ApiClient(port);
        assertThat(signedInAdmin.signIn("old-admin@demo.test", "brand-new-secret-1").status())
                .isEqualTo(200);
        assertThat(accounts.alignPassword("old-admin@demo.test", "brand-new-secret-1"))
                .isFalse(); // already right: the password stays...
        assertThat(signedInAdmin.get("/api/me").status())
                .isEqualTo(401); // ...but its sessions still end (a cleanup missed earlier)
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> accounts.alignPassword("old-admin@demo.test", "short"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageNotContaining("short");
        // no secret configured: a random password nobody knows
        assertThat(accounts.alignPassword("old-admin@demo.test", null)).isTrue();
        assertThat(new ApiClient(port).signIn("old-admin@demo.test", "brand-new-secret-1").status())
                .isEqualTo(401);

        jdbc.sql(
                        "delete from spring_session_attributes where session_primary_id in"
                                + " (select primary_id from spring_session where principal_name = ?)")
                .param("old-admin@demo.test")
                .update();
        jdbc.sql("delete from spring_session where principal_name = ?")
                .param("old-admin@demo.test")
                .update();
        jdbc.sql(
                        "delete from audit_log where entity_id = (select id from app_user where email = ?)")
                .param("old-admin@demo.test")
                .update();
        jdbc.sql("delete from app_user where email = ?").param("old-admin@demo.test").update();
    }

    @Test
    void NFR06_adminSecretMustDifferFromThePublicPassword() {
        DemoProperties shared =
                new DemoProperties(true, "same-secret-123", "same-secret-123", 1, 1, "03:00");

        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> DemoSeeder.refuseSharedAdminPassword(shared))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageNotContaining("same-secret-123"); // never print a password
    }
}
