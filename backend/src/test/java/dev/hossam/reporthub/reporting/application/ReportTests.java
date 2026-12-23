package dev.hossam.reporthub.reporting.application;

import static org.assertj.core.api.Assertions.assertThat;

import dev.hossam.reporthub.ApiClient;
import dev.hossam.reporthub.ApiClient.BinaryResponse;
import dev.hossam.reporthub.TestDatabase;
import dev.hossam.reporthub.TestImages;
import dev.hossam.reporthub.TestcontainersConfiguration;
import dev.hossam.reporthub.analytics.application.ThresholdService;
import dev.hossam.reporthub.analytics.application.ThresholdService.ThresholdInput;
import dev.hossam.reporthub.datasets.application.TemplateAdminService;
import dev.hossam.reporthub.datasets.application.TemplateAdminService.TemplateInput;
import dev.hossam.reporthub.datasets.domain.Template;
import dev.hossam.reporthub.datasets.domain.TemplateFixtures;
import dev.hossam.reporthub.reporting.application.ReportService.ReportRequest;
import dev.hossam.reporthub.shared.security.SignedInUser;
import dev.hossam.reporthub.sites.application.CompanySettingsService;
import dev.hossam.reporthub.sites.application.CompanySettingsService.CompanyInput;
import java.math.BigDecimal;
import java.sql.Date;
import java.text.Normalizer;
import java.time.YearMonth;
import java.util.List;
import java.util.Set;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.AfterEach;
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

/** US-12, BR-05, NFR-03 and the threat model rows of spec F6, on real PostgreSQL. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class ReportTests {

    private static final String PASSWORD = "correct-horse-1";
    private static final YearMonth OCT = YearMonth.of(2026, 10);

    @Value("${local.server.port}")
    int port;

    @Autowired JdbcClient jdbc;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired TemplateAdminService templateAdmin;
    @Autowired CompanySettingsService company;
    @Autowired ThresholdService thresholds;
    @Autowired ReportService reports;
    @Autowired ReportThrottle throttle;

    private long wh1;
    private long wh2;
    private long wh5;
    private long adminId;
    private long nourId;
    private Template climate;
    private long avgTemp;
    private java.util.Map<String, Object> originalCompany;

    @BeforeEach
    void data() {
        TestDatabase.deleteUsersAndSites(jdbc);
        originalCompany =
                jdbc.sql("select name_en, name_ar, timezone from company_settings where id = 1")
                        .query()
                        .singleRow();
        wh1 = site("WH-01", "Nasr City", "مستودع مدينة نصر");
        wh2 = site("WH-02", "Obour", "مستودع العبور");
        wh5 = site("WH-05", "Borg", "مستودع برج العرب");
        adminId = user("admin@acme.test", "Admin", "ADMIN", List.of());
        nourId = user("nour@acme.test", "Nour", "VIEWER", List.of(wh1, wh2));
        company.update(
                adminId, new CompanyInput("Acme Facilities", "أكمي للمرافق", "Africa/Cairo"));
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
                                List.of(TemplateFixtures.avgTemp()),
                                Set.of(wh1, wh2, wh5)));
        avgTemp = climate.kpis().getFirst().id();
        thresholds.set(adminId, avgTemp, new ThresholdInput("ABOVE", bd("25"), bd("30")));
        // WH-01: 3,000 readings at 20 °C; WH-02: 1,000 at 30 °C (critical) → 22.5 °C over both
        value(wh1, OCT, "20", "60000", "3000", "OK");
        value(wh2, OCT, "30", "30000", "1000", "CRITICAL");
    }

    @AfterEach
    void cleanUp() {
        TestDatabase.deleteUsersAndSites(jdbc);
        // shared database: put the company back as it was, without the logo
        jdbc.sql(
                        "update company_settings set name_en = ?, name_ar = ?, timezone = ?, logo = null,"
                                + " logo_content_type = null where id = 1")
                .params(
                        originalCompany.get("name_en"),
                        originalCompany.get("name_ar"),
                        originalCompany.get("timezone"))
                .update();
    }

    private long site(String code, String en, String ar) {
        return jdbc.sql(
                        "insert into site (code, name_en, name_ar, active) values (?, ?, ?, true) returning id")
                .params(code, en, ar)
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

    private void value(long site, YearMonth month, String v, String a, String b, String severity) {
        long upload =
                jdbc.sql(
                                "insert into upload (site_id, template_id, period_month, version, status, file_name,"
                                        + " file_size, row_count, uploaded_by) values (?, ?, ?, 1, 'ACTIVE', 'f.csv', 9, 1, ?)"
                                        + " returning id")
                        .params(site, climate.id(), Date.valueOf(month.atDay(1)), adminId)
                        .query(Long.class)
                        .single();
        jdbc.sql(
                        "insert into kpi_value (upload_id, kpi_id, site_id, period_month, value, part_a, part_b,"
                                + " severity) values (?, ?, ?, ?, ?::numeric, ?::numeric, ?::numeric, ?)")
                .params(upload, avgTemp, site, Date.valueOf(month.atDay(1)), v, a, b, severity)
                .update();
    }

    private ApiClient signedIn(String email) {
        ApiClient client = new ApiClient(port);
        assertThat(client.signIn(email, PASSWORD).status()).isEqualTo(200);
        return client;
    }

    private String body(String lang, String siteIds) {
        return "{\"templateId\":"
                + climate.id()
                + ",\"from\":\"2026-10\",\"to\":\"2026-10\""
                + (siteIds == null ? "" : ",\"siteIds\":[" + siteIds + "]")
                + ",\"lang\":\""
                + lang
                + "\"}";
    }

    private record Viewer(long id, String roleName, Set<Long> siteIds) implements SignedInUser {
        @Override
        public boolean mustChangePassword() {
            return false;
        }
    }

    private String html(String lang) {
        return reports.html(
                new Viewer(nourId, "VIEWER", Set.of(wh1, wh2)),
                new ReportRequest(climate.id(), "2026-10", "2026-10", List.of(), lang));
    }

    /** PDF text with Arabic presentation forms folded back to plain letters. */
    private static String text(byte[] pdf) throws Exception {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            String text =
                    new PDFTextStripper().getText(doc).replace("\u2066", "").replace("\u2069", "");
            return Normalizer.normalize(text, Normalizer.Form.NFKC);
        }
    }

    @Test
    void US12_arabicPdfHasCompanyNameAndRtl() throws Exception {
        BinaryResponse r =
                signedIn("nour@acme.test").postForBytes("/api/reports", body("ar", null));

        assertThat(r.status()).isEqualTo(200);
        assertThat(r.headers().getContentType().toString()).isEqualTo("application/pdf");
        assertThat(r.headers().getFirst(HttpHeaders.CONTENT_DISPOSITION))
                .contains("attachment")
                .contains("report-climate-2026-10-2026-10-ar.pdf");
        assertThat(r.headers().getFirst(HttpHeaders.CACHE_CONTROL)).isEqualTo("no-store");
        assertThat(new String(r.body(), 0, 5)).isEqualTo("%PDF-");
        String text = text(r.body());
        // extraction may give the visual (reversed) order of Arabic runs; either way the letters
        // are there
        String name = "أكمي للمرافق";
        assertThat(
                        text.contains(name)
                                || text.contains(new StringBuilder(name).reverse().toString()))
                .as("Arabic company name in: %s", text)
                .isTrue();

        String html = html("ar");
        assertThat(html).contains("dir=\"rtl\"").contains("lang=\"ar\"").contains("أكمي للمرافق");
        assertThat(html)
                .contains(
                        "<span dir=\"ltr\" class=\"ltr\">\u206622.5 °C\u2069</span>"); // spike rule
        // 1
    }

    @Test
    void US12_pdfNumbersEqualDashboard() throws Exception {
        ApiClient nour = signedIn("nour@acme.test");
        Number card =
                nour.get("/api/dashboard?templateId=" + climate.id() + "&from=2026-10&to=2026-10")
                        .json("$.kpis[0].value");

        String text = text(nour.postForBytes("/api/reports", body("en", null)).body());

        assertThat(card.doubleValue()).isEqualTo(22.5);
        assertThat(text).contains("22.5 °C"); // the same roll-up, the same format
        assertThat(text).contains("!! Critical"); // WH-02's month is an outlier
        assertThat(text).contains("WH-02 · Obour").contains("30 °C or more");
        assertThat(text).contains("All sites (2)").contains("Acme Facilities");
        assertThat(text).contains("Page 1 of 1");
    }

    @Test
    void US12_chartsPerKpiWithLimitsLegend() {
        String html = html("ar");

        // a trend and a site comparison for the one KPI, inline SVG with an integer size
        assertThat(html.split("<svg", -1)).hasSize(3);
        assertThat(html).contains("viewBox=\"0 0 320 190\"");
        // the legend keeps each limit LTR inside the Arabic sentence (spike rule 1)
        assertThat(html)
                .contains("الخطوط المتقطعة:")
                .contains("<span dir=\"ltr\" class=\"ltr\">\u206625 °C\u2069</span>");
    }

    @Test
    void US12_noLogoShowsNameOnly_logoIsInline() {
        assertThat(html("en")).doesNotContain("<img").contains("Acme Facilities");

        company.uploadLogo(adminId, TestImages.png(200, 100));

        assertThat(html("en"))
                .contains("<img class=\"logo\"")
                .contains("src=\"data:image/png;base64,");
    }

    @Test
    void US12_htmlInSiteNameIsEscaped() {
        jdbc.sql(
                        "update site set name_en = '<b>x</b><img src=http://evil.test/a.png>' where id = ?")
                .param(wh2)
                .update();

        String html = html("en");

        assertThat(html).contains("&lt;b&gt;x&lt;/b&gt;").doesNotContain("<b>x</b>");
        assertThat(html).doesNotContain("<img src=\"http");
    }

    @Test
    void US12_outliersCappedAt1000() throws Exception {
        // 12 sites × 36 months × 1 KPI would be 432; use three KPIs' worth of months and sites
        List<Long> extra =
                java.util.stream.IntStream.rangeClosed(10, 39)
                        .mapToObj(i -> site("WH-" + i, "S" + i, "S" + i))
                        .toList();
        jdbc.sql(
                        "insert into upload (site_id, template_id, period_month, version, status, file_name,"
                                + " file_size, row_count, uploaded_by) select s, ?, m, 1, 'ACTIVE', 'f.csv', 9, 1, ?"
                                + " from unnest(?) s, generate_series(date '2023-11-01', date '2026-10-01',"
                                + " interval '1 month') m")
                .params(climate.id(), adminId, extra.toArray(Long[]::new))
                .update();
        jdbc.sql(
                        "insert into kpi_value (upload_id, kpi_id, site_id, period_month, value, part_a, part_b,"
                                + " severity) select id, ?, site_id, period_month, 31, 31, 1, 'CRITICAL' from upload"
                                + " where site_id = any(?)")
                .params(avgTemp, extra.toArray(Long[]::new))
                .update();

        BinaryResponse r =
                signedIn("admin@acme.test")
                        .postForBytes(
                                "/api/reports",
                                "{\"templateId\":"
                                        + climate.id()
                                        + ",\"from\":\"2023-11\",\"to\":\"2026-10\",\"lang\":\"en\"}");

        assertThat(r.status()).isEqualTo(200);
        String text = text(r.body());
        assertThat(text).contains("1,000 of 1,081 shown"); // 30 × 36 + WH-02's October
    }

    @Test
    void BR05_reportForUnassignedSiteIs403() {
        BinaryResponse r =
                signedIn("nour@acme.test").postForBytes("/api/reports", body("en", "" + wh5));

        assertThat(r.status()).isEqualTo(403);
        assertThat(new String(r.body())).contains("SITE_NOT_ASSIGNED");
    }

    @Test
    void US12_secondReportWhileRunningIs429() {
        ApiClient nour = signedIn("nour@acme.test");

        try (ReportThrottle.Permit running = throttle.tryEnter(nourId).orElseThrow()) {
            BinaryResponse r = nour.postForBytes("/api/reports", body("en", null));

            assertThat(r.status()).isEqualTo(429);
            assertThat(r.headers().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("5");
            assertThat(new String(r.body())).contains("REPORT_IN_PROGRESS");
        }
        assertThat(nour.postForBytes("/api/reports", body("en", null)).status()).isEqualTo(200);
    }

    @Test
    void US12_requestRules() {
        ApiClient nour = signedIn("nour@acme.test");

        BinaryResponse noLang =
                nour.postForBytes(
                        "/api/reports",
                        "{\"templateId\":"
                                + climate.id()
                                + ",\"from\":\"2026-10\",\"to\":\"2026-10\"}");
        assertThat(noLang.status()).isEqualTo(400);
        assertThat(new String(noLang.body())).contains("\"lang\"").contains("REQUIRED");

        BinaryResponse future =
                nour.postForBytes(
                        "/api/reports",
                        "{\"templateId\":"
                                + climate.id()
                                + ",\"from\":\"2999-01\",\"to\":\"2999-01\",\"lang\":\"en\"}");
        assertThat(new String(future.body())).contains("FUTURE_MONTH");
    }

    @Test
    void BR05_whoMayGenerate_andCsrf() {
        ApiClient anonymous = new ApiClient(port);
        anonymous.get("/api/me");
        assertThat(anonymous.postForBytes("/api/reports", body("en", null)).status())
                .isEqualTo(401);
        assertThat(
                        signedIn("admin@acme.test")
                                .postForBytes("/api/reports", body("en", null))
                                .status())
                .isEqualTo(200);
        assertThat(
                        signedIn("nour@acme.test")
                                .postWithoutCsrf("/api/reports", body("en", null))
                                .status())
                .isEqualTo(403);
    }

    private static BigDecimal bd(String v) {
        return new BigDecimal(v);
    }
}
