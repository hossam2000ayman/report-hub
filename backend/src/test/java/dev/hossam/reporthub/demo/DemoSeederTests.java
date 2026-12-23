package dev.hossam.reporthub.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.hossam.reporthub.ApiClient;
import dev.hossam.reporthub.ApiClient.Response;
import dev.hossam.reporthub.TestcontainersConfiguration;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.context.ActiveProfiles;

/**
 * Spec F5 §6 / D-2 with a small data set (2 readings a day): the demo is built through the real
 * upload path on its own database (own Spring context, own container), tells its story, and runs
 * only once.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "reporthub.demo.password=demo-password-123",
            "reporthub.demo.readings-per-day=2"
        })
@ActiveProfiles({"test", "demo"})
@Import(TestcontainersConfiguration.class)
class DemoSeederTests {

    @Value("${local.server.port}")
    int port;

    @Autowired JdbcClient jdbc;
    @Autowired DemoSeeder seeder;

    private long count(String sql, Object... params) {
        return jdbc.sql(sql).params(params).query(Long.class).single();
    }

    private ApiClient signedIn(String email) {
        ApiClient client = new ApiClient(port);
        assertThat(client.signIn(email, "demo-password-123").status()).isEqualTo(200);
        return client;
    }

    @Test
    void F52_demoIsBuiltThroughTheRealUploadPath() {
        assertThat(count("select count(*) from site")).isEqualTo(18);
        assertThat(count("select count(*) from dataset_template where locked")).isEqualTo(2);
        // 13 warehouses × 24 months − 2 missing + 1 replaced version, and 5 branches × 24 months
        assertThat(
                        count(
                                "select count(*) from upload u join dataset_template t on t.id = u.template_id"
                                        + " where t.name_en = 'Climate'"))
                .isEqualTo(13 * 24 - 2 + 1);
        assertThat(
                        count(
                                "select count(*) from upload u join dataset_template t on t.id = u.template_id"
                                        + " where t.name_en = 'Branch sales'"))
                .isEqualTo(5 * 24);
        assertThat(count("select count(*) from upload where status = 'SUPERSEDED'")).isEqualTo(1);
        // KPIs and severities were computed by the real code on upload
        assertThat(count("select count(*) from kpi_value"))
                .isEqualTo((13 * 24 - 2) * 5 + 5 * 24 * 3);
        assertThat(count("select count(*) from kpi_value where severity = 'CRITICAL'"))
                .isPositive();
        assertThat(count("select count(*) from audit_log where action = 'UPLOAD_REPLACED'"))
                .isEqualTo(1);
        assertThat(count("select count(*) from app_user where must_change_password")).isZero();
    }

    @Test
    void F52_storyShowsOnTheDashboard() {
        ApiClient viewer = signedIn(DemoSeeder.VIEWER_EMAIL);
        long climate = count("select id from dataset_template where name_en = 'Climate'");
        YearMonth last =
                YearMonth.from(java.time.Instant.now().atZone(java.time.ZoneId.of("Africa/Cairo")))
                        .minusMonths(1);

        Response r =
                viewer.get(
                        "/api/dashboard?templateId="
                                + climate
                                + "&from="
                                + last.minusMonths(11)
                                + "&to="
                                + last);

        assertThat(r.status()).isEqualTo(200);
        List<Integer> missing = r.json("$.missing.siteIds");
        List<Long> expected =
                jdbc.sql("select id from site where code in ('WH-11', 'WH-12') order by id")
                        .query(Long.class)
                        .list();
        assertThat(missing.stream().map(Integer::longValue).toList()).isEqualTo(expected);
        assertThat((Integer) r.json("$.totalAlerts")).isPositive();
        // the uploader sees WH-03 only
        ApiClient uploader = signedIn(DemoSeeder.UPLOADER_EMAIL);
        List<Integer> uploaderSites =
                uploader.get(
                                "/api/dashboard?templateId="
                                        + climate
                                        + "&from="
                                        + last
                                        + "&to="
                                        + last)
                        .json("$.bySite[*].siteId");
        assertThat(uploaderSites)
                .containsOnly((int) count("select id from site where code = 'WH-03'"));
    }

    @Test
    void F52_runsOnlyOnAnEmptyDatabase() throws Exception {
        long uploads = count("select count(*) from upload");

        seeder.run(null); // sites exist now: nothing happens

        assertThat(count("select count(*) from upload")).isEqualTo(uploads);
    }

    @Test
    void H4_publicAccountsAlwaysTakeTheAdvertisedPassword() {
        // a demo seeded under an older DEMO_PASSWORD: the banner shows the new one (GET /api/demo)
        for (String email : List.of(DemoSeeder.UPLOADER_EMAIL, DemoSeeder.VIEWER_EMAIL)) {
            jdbc.sql(
                            "update app_user set password_hash = (select password_hash from app_user"
                                    + " where email = :admin) where email = :email")
                    .param("admin", DemoSeeder.ADMIN_EMAIL)
                    .param("email", email)
                    .update();
            assertThat(new ApiClient(port).signIn(email, "demo-password-123").status())
                    .isEqualTo(401);
        }

        seeder.run(null); // a restart on the seeded database

        signedIn(DemoSeeder.UPLOADER_EMAIL);
        signedIn(DemoSeeder.VIEWER_EMAIL);
    }

    @Test
    void F52_refusesProd() {
        MockEnvironment prod = new MockEnvironment();
        prod.setActiveProfiles("prod", "demo");

        assertThatThrownBy(() -> DemoSeeder.refuseProd(prod))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("prod");
        DemoSeeder.refuseProd(new MockEnvironment()); // anything else is fine
    }
}
