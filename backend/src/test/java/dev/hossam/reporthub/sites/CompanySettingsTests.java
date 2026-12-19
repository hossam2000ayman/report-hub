package dev.hossam.reporthub.sites;

import static org.assertj.core.api.Assertions.assertThat;

import dev.hossam.reporthub.ApiClient;
import dev.hossam.reporthub.TestDatabase;
import dev.hossam.reporthub.TestImages;
import dev.hossam.reporthub.TestcontainersConfiguration;
import dev.hossam.reporthub.sites.application.CompanySettingsService;
import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

/** Spec F2 §2 "Company settings" (US-17, BR-07, D-4, D-5, D-6, D-7). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class CompanySettingsTests {

    private static final String PASSWORD = "correct-horse-1";

    @Value("${local.server.port}")
    int port;

    @Autowired JdbcClient jdbc;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired CompanySettingsService companySettings;

    private ApiClient admin;
    private ApiClient viewer;

    @BeforeEach
    void defaultsAndUsers() {
        TestDatabase.deleteUsers(jdbc);
        jdbc.sql(
                        "update company_settings set name_en = 'My company', name_ar = 'شركتي',"
                                + " timezone = 'Africa/Cairo', logo = null, logo_content_type = null")
                .update();
        user("admin@acme.test", "ADMIN");
        user("viewer@acme.test", "VIEWER");
        admin = signedIn("admin@acme.test");
        viewer = signedIn("viewer@acme.test");
    }

    private void user(String email, String role) {
        jdbc.sql(
                        "insert into app_user (email, password_hash, display_name, role,"
                                + " must_change_password) values (?, ?, ?, ?, false)")
                .params(email, passwordEncoder.encode(PASSWORD), email, role)
                .update();
    }

    private ApiClient signedIn(String email) {
        ApiClient api = new ApiClient(port);
        assertThat(api.signIn(email, PASSWORD).status()).isEqualTo(200);
        return api;
    }

    private static String settings(String timezone) {
        return """
        {"nameEn":" Acme Facilities ","nameAr":"أكمي للمرافق","timezone":"%s"}
        """
                .formatted(timezone);
    }

    private List<Map<String, Object>> audit(String action) {
        return jdbc.sql("select details::text as details from audit_log where action = ?")
                .param(action)
                .query()
                .listOfRows();
    }

    @Test
    void US17_adminSetsNamesAndTimeZone_audited() {
        var update = admin.put("/api/company", settings("Asia/Riyadh"));

        assertThat(update.status()).isEqualTo(200);
        var company = viewer.get("/api/company");
        assertThat(company.<String>json("$.nameEn")).isEqualTo("Acme Facilities"); // trimmed
        assertThat(company.<String>json("$.nameAr")).isEqualTo("أكمي للمرافق");
        assertThat(company.<String>json("$.timezone")).isEqualTo("Asia/Riyadh");
        assertThat(company.<Boolean>json("$.hasLogo")).isFalse();
        assertThat(companySettings.zone()).isEqualTo(ZoneId.of("Asia/Riyadh")); // BR-07 for F4/F5
        assertThat((String) audit("COMPANY_UPDATED").getFirst().get("details"))
                .contains("Africa/Cairo")
                .contains("Asia/Riyadh");
    }

    @Test
    void US17_unknownOrOffsetTimeZoneIs400() {
        var response = admin.put("/api/company", settings("+02:00"));

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.<String>json("$.errors[0].column")).isEqualTo("timezone");
        assertThat(response.<String>json("$.errors[0].code")).isEqualTo("UNKNOWN_TIME_ZONE");
    }

    @Test
    void US17_logoRoundTripSameBytesAndType() {
        byte[] png = TestImages.png(200, 80);

        var upload = admin.putFile("/api/company/logo", "file", "logo.png", png, "image/png");

        assertThat(upload.status()).isEqualTo(204);
        assertThat(viewer.get("/api/company").<Boolean>json("$.hasLogo")).isTrue();
        var logo = viewer.get("/api/company/logo");
        assertThat(logo.status()).isEqualTo(200);
        assertThat(logo.headers().getContentType()).hasToString("image/png");
        assertThat(logo.headers().getFirst(HttpHeaders.CACHE_CONTROL)).contains("no-cache");
        assertThat(logo.headers().getFirst("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(viewer.getBytes("/api/company/logo")).isEqualTo(png);
        assertThat((String) audit("COMPANY_LOGO_UPDATED").getFirst().get("details"))
                .contains("image/png")
                .contains(String.valueOf(png.length));
    }

    /** Stored XSS defence: the declared type and file name are ignored; the bytes decide. */
    @Test
    void US17_fakePngIs415_oldLogoKept() {
        byte[] real = TestImages.jpeg(50, 50);
        admin.putFile("/api/company/logo", "file", "logo.jpg", real, "image/jpeg");
        byte[] html = "<html><script>alert(1)</script></html>".getBytes(StandardCharsets.UTF_8);

        var response = admin.putFile("/api/company/logo", "file", "logo.png", html, "image/png");

        assertThat(response.status()).isEqualTo(415);
        assertThat(response.<String>json("$.code")).isEqualTo("UNSUPPORTED_FILE_TYPE");
        assertThat(viewer.getBytes("/api/company/logo")).isEqualTo(real);
    }

    @Test
    void US17_logoOver1MiBIs413() {
        byte[] big = Arrays.copyOf(TestImages.png(10, 10), 1_500_000);

        var response = admin.putFile("/api/company/logo", "file", "big.png", big, "image/png");

        assertThat(response.status()).isEqualTo(413);
        assertThat(response.<String>json("$.code")).isEqualTo("FILE_TOO_LARGE");
    }

    @Test
    void US17_hugeDimensionsAre400ImageTooLarge() {
        byte[] bomb = TestImages.pngHeaderClaiming(20_000, 20_000);

        var response = admin.putFile("/api/company/logo", "file", "bomb.png", bomb, "image/png");

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.<String>json("$.errors[0].code")).isEqualTo("IMAGE_TOO_LARGE");
    }

    @Test
    void US17_noLogoIs404() {
        assertThat(viewer.get("/api/company/logo").status()).isEqualTo(404);
    }

    @Test
    void US17_viewerCanReadButNotChange() {
        assertThat(viewer.get("/api/company").status()).isEqualTo(200);
        assertThat(viewer.put("/api/company", settings("Asia/Riyadh")).status()).isEqualTo(403);
        assertThat(
                        viewer.putFile(
                                        "/api/company/logo",
                                        "file",
                                        "logo.png",
                                        TestImages.png(10, 10),
                                        "image/png")
                                .status())
                .isEqualTo(403);
    }

    @Test
    void BR09_sameSettingsAgainWritesNoAudit() {
        admin.put("/api/company", settings("Asia/Riyadh"));

        admin.put("/api/company", settings("Asia/Riyadh"));

        assertThat(audit("COMPANY_UPDATED")).hasSize(1);
    }
}
