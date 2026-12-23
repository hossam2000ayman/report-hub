package dev.hossam.reporthub.ingestion;

import static org.assertj.core.api.Assertions.assertThat;

import dev.hossam.reporthub.ApiClient;
import dev.hossam.reporthub.ApiClient.Response;
import dev.hossam.reporthub.TestDatabase;
import dev.hossam.reporthub.TestcontainersConfiguration;
import dev.hossam.reporthub.datasets.application.TemplateAdminService;
import dev.hossam.reporthub.datasets.application.TemplateAdminService.TemplateInput;
import dev.hossam.reporthub.datasets.domain.Aggregation;
import dev.hossam.reporthub.datasets.domain.ColumnType;
import dev.hossam.reporthub.datasets.domain.KpiDefinition;
import dev.hossam.reporthub.datasets.domain.TemplateColumn;
import dev.hossam.reporthub.datasets.domain.TemplateFixtures;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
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
 * Spec F4 §2 / §3 (US-06, US-07, US-08, BR-01, BR-02, BR-05, BR-08, BR-09, BR-11) on the real
 * server.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class UploadApiTests {

    private static final String PASSWORD = "correct-horse-1";
    private static final String XLSX =
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final List<Object> HEADER = List.of("Date", "Temperature (°C)", "Humidity (%)");

    @Value("${local.server.port}")
    int port;

    @Autowired JdbcClient jdbc;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired TemplateAdminService templateAdmin;

    private long wh3;
    private long wh5;
    private long wh7;
    private long climate;
    private long sales;
    private ApiClient admin;
    private ApiClient sara;

    @BeforeEach
    void data() {
        TestDatabase.deleteUsersAndSites(jdbc);
        wh3 = site("WH-03");
        wh5 = site("WH-05");
        wh7 = site("WH-07");
        long adminId = user("admin@acme.test", "ADMIN", List.of());
        user("sara@acme.test", "UPLOADER", List.of(wh3, wh7));
        user("viewer@acme.test", "VIEWER", List.of(wh3));
        climate =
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
                                        List.of(
                                                TemplateFixtures.avgTemp(),
                                                TemplateFixtures.pctHot()),
                                        Set.of(wh3, wh5, wh7)))
                        .id();
        sales =
                templateAdmin
                        .create(
                                adminId,
                                new TemplateInput(
                                        "Sales",
                                        "المبيعات",
                                        List.of(
                                                new TemplateColumn(
                                                        null,
                                                        "sale_date",
                                                        "Sale date",
                                                        "تاريخ البيع",
                                                        ColumnType.DATE,
                                                        true,
                                                        null,
                                                        null,
                                                        null),
                                                new TemplateColumn(
                                                        null,
                                                        "amount",
                                                        "Amount",
                                                        "المبلغ",
                                                        ColumnType.NUMBER,
                                                        true,
                                                        null,
                                                        null,
                                                        null)),
                                        List.of(
                                                new KpiDefinition(
                                                        null,
                                                        "total",
                                                        "Total",
                                                        "الإجمالي",
                                                        Aggregation.SUM,
                                                        "amount",
                                                        null,
                                                        null,
                                                        null)),
                                        Set.of(wh5)))
                        .id();
        jdbc.sql("update site set active = false where id = ?").param(wh7).update(); // BR-08
        admin = signedIn("admin@acme.test");
        sara = signedIn("sara@acme.test");
    }

    private long site(String code) {
        return jdbc.sql(
                        "insert into site (code, name_en, name_ar, active) values (?, ?, ?, true) returning id")
                .params(code, code, code)
                .query(Long.class)
                .single();
    }

    private long user(String email, String role, List<Long> sites) {
        long id =
                jdbc.sql(
                                "insert into app_user (email, password_hash, display_name, role, must_change_password)"
                                        + " values (?, ?, ?, ?, false) returning id")
                        .params(
                                email,
                                passwordEncoder.encode(PASSWORD),
                                email.substring(0, email.indexOf('@')),
                                role)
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

    /**
     * A climate file for October 2026 with {@code days} rows; {@code temps} overrides some cells.
     */
    private static byte[] climateFile(int days, Map<Integer, Object> temps) {
        List<List<Object>> rows = new ArrayList<>();
        rows.add(HEADER);
        for (int day = 1; day <= days; day++) {
            rows.add(
                    Arrays.asList(
                            LocalDate.of(2026, 10, day),
                            temps.getOrDefault(day, 20.0 + day),
                            50.0));
        }
        return TestSpreadsheets.xlsx(rows);
    }

    private static Response upload(
            ApiClient client,
            long site,
            long template,
            String month,
            String name,
            byte[] bytes,
            String type) {
        return client.postFile(
                "/api/uploads",
                Map.of(
                        "siteId",
                        String.valueOf(site),
                        "templateId",
                        String.valueOf(template),
                        "month",
                        month),
                "file",
                name,
                bytes,
                type,
                true);
    }

    private Response uploadClimate(ApiClient client, long site, byte[] bytes) {
        return upload(client, site, climate, "2026-10", "climate.xlsx", bytes, XLSX);
    }

    private long count(String sql) {
        return jdbc.sql(sql).query(Long.class).single();
    }

    @Test
    void US06_validXlsxAccepted_kpisStored_audited() {
        Response r = uploadClimate(sara, wh3, climateFile(30, Map.of()));

        assertThat(r.status()).as(r.body()).isEqualTo(201);
        assertThat(r.headers().getLocation())
                .hasToString("/api/uploads/" + r.json("$.upload.id") + "/history");
        assertThat((Integer) r.json("$.upload.version")).isEqualTo(1);
        assertThat((Integer) r.json("$.upload.rowCount")).isEqualTo(30);
        assertThat((Boolean) r.json("$.replacedPrevious")).isFalse();
        assertThat((String) r.json("$.upload.status")).isEqualTo("ACTIVE");
        assertThat((String) r.json("$.upload.month")).isEqualTo("2026-10");
        assertThat((String) r.json("$.upload.uploadedBy")).isEqualTo("sara");
        assertThat((String) r.json("$.upload.fileName")).isEqualTo("climate.xlsx");
        assertThat(((Number) r.json("$.upload.fileSize")).longValue()).isPositive();
        assertThat((List<?>) r.json("$.alerts")).isEmpty();

        assertThat(count("select count(*) from data_row")).isEqualTo(30);
        assertThat(count("select count(*) from kpi_value"))
                .isEqualTo(2); // avg_temp, pct_temp_hot (BR-04)
        assertThat(
                        jdbc.sql("select locked from dataset_template where id = ?")
                                .param(climate)
                                .query(Boolean.class)
                                .single())
                .isTrue(); // BR-11
        String details =
                jdbc.sql("select details::text from audit_log where action = 'UPLOAD_ACCEPTED'")
                        .query(String.class)
                        .single();
        assertThat(details)
                .contains("\"rowCount\": 30", "climate.xlsx")
                .doesNotContain("21.0", "2026-10-01"); // BR-09
        // the stored row is typed by column key (ADR-004)
        assertThat(
                        jdbc.sql("select row_values::text from data_row where row_no = 2")
                                .query(String.class)
                                .single())
                .isEqualTo(
                        "{\"humidity_pct\": 50, \"reading_date\": \"2026-10-01\", \"temperature_c\": 21}");
    }

    @Test
    void US06_csvWithBomAndArabicHeadersAccepted() {
        String csv =
                "التاريخ,درجة الحرارة (°م),الرطوبة (%)\r\n2026-10-01,٢٣٫٥,40\r\n2026-10-02,24,41\r\n";
        Response r =
                upload(
                        sara,
                        wh3,
                        climate,
                        "2026-10",
                        "climate.csv",
                        TestSpreadsheets.csv(csv, true, StandardCharsets.UTF_8),
                        "text/csv");
        assertThat(r.status()).as(r.body()).isEqualTo(201);
        assertThat((Integer) r.json("$.upload.rowCount")).isEqualTo(2);
    }

    @Test
    void BR02_rejectsWholeFileWhenOneRowInvalid() {
        Response r =
                uploadClimate(
                        sara, wh3, climateFile(30, Map.of(14, "abc"))); // the 14th day is row 15

        assertThat(r.status()).isEqualTo(422);
        assertThat((String) r.json("$.code")).isEqualTo("UPLOAD_VALIDATION_FAILED");
        assertThat((Integer) r.json("$.errors[0].row")).isEqualTo(15);
        assertThat((String) r.json("$.errors[0].column")).isEqualTo("Temperature (°C)");
        assertThat((String) r.json("$.errors[0].code")).isEqualTo("NOT_A_NUMBER");
        assertThat((String) r.json("$.errors[0].message")).isEqualTo("must be a number");
        assertThat((String) r.json("$.errors[0].value")).isEqualTo("abc");
        assertThat((Integer) r.json("$.totalErrors")).isEqualTo(1);
        assertThat((Boolean) r.json("$.truncated")).isFalse();
        // nothing at all was written, and the template is still editable
        assertThat(count("select count(*) from upload")).isZero();
        assertThat(count("select count(*) from data_row")).isZero();
        assertThat(count("select count(*) from kpi_value")).isZero();
        assertThat(count("select count(*) from audit_log where action like 'UPLOAD%'")).isZero();
        assertThat(
                        jdbc.sql("select locked from dataset_template where id = ?")
                                .param(climate)
                                .query(Boolean.class)
                                .single())
                .isFalse();
    }

    @Test
    void BR03_headerProblemsReportedBeforeRows() {
        byte[] file =
                TestSpreadsheets.xlsx(
                        List.of(
                                List.of("Date", "Temp", "Humidity (%)", "Notes"),
                                List.of(LocalDate.of(2026, 10, 1), "abc", 50.0, "x")));
        Response r = uploadClimate(sara, wh3, file);
        assertThat(r.status()).isEqualTo(422);
        List<String> codes = r.json("$.errors[*].code");
        assertThat(codes).containsExactly("HEADER_MISSING", "HEADER_UNKNOWN", "HEADER_UNKNOWN");
        assertThat(r.body()).doesNotContain("\"value\""); // no row errors (D-5)
    }

    @Test
    void BR10_dateOutsideMonthRejected() {
        List<List<Object>> rows =
                List.of(HEADER, Arrays.asList(LocalDate.of(2026, 11, 1), 20.0, 50.0));
        Response r = uploadClimate(sara, wh3, TestSpreadsheets.xlsx(rows));
        assertThat(r.status()).isEqualTo(422);
        assertThat((String) r.json("$.errors[0].code")).isEqualTo("DATE_OUTSIDE_MONTH");
    }

    @Test
    void US08_reuploadSupersedesAndKeepsHistory() {
        Response v1 = uploadClimate(sara, wh3, climateFile(10, Map.of()));
        Response v2 = uploadClimate(admin, wh3, climateFile(5, Map.of(1, 40.0)));

        assertThat(v2.status()).as(v2.body()).isEqualTo(201);
        assertThat((Integer) v2.json("$.upload.version")).isEqualTo(2);
        assertThat((Boolean) v2.json("$.replacedPrevious")).isTrue();
        long v1Id = ((Number) v1.json("$.upload.id")).longValue();
        long v2Id = ((Number) v2.json("$.upload.id")).longValue();
        assertThat(
                        jdbc.sql("select status from upload where id = ?")
                                .param(v1Id)
                                .query(String.class)
                                .single())
                .isEqualTo("SUPERSEDED");
        assertThat(count("select count(*) from data_row where upload_id = " + v1Id))
                .isEqualTo(10); // kept, read-only
        // the month's KPIs are the new file's only (BR-04)
        assertThat(count("select count(*) from kpi_value where upload_id = " + v2Id)).isEqualTo(2);
        assertThat(count("select count(*) from kpi_value where upload_id = " + v1Id)).isZero();
        assertThat(count("select count(*) from audit_log where action = 'UPLOAD_REPLACED'"))
                .isEqualTo(1);
    }

    @Test
    void US08_rejectedReuploadKeepsOldVersionActive() {
        Response v1 = uploadClimate(sara, wh3, climateFile(10, Map.of()));
        long v1Id = ((Number) v1.json("$.upload.id")).longValue();
        String kpisBefore =
                jdbc.sql("select string_agg(value::text, ',' order by kpi_id) from kpi_value")
                        .query(String.class)
                        .single();

        assertThat(uploadClimate(sara, wh3, climateFile(10, Map.of(3, "x"))).status())
                .isEqualTo(422);

        assertThat(
                        jdbc.sql("select status from upload where id = ?")
                                .param(v1Id)
                                .query(String.class)
                                .single())
                .isEqualTo("ACTIVE");
        assertThat(count("select count(*) from upload")).isEqualTo(1);
        assertThat(
                        jdbc.sql(
                                        "select string_agg(value::text, ',' order by kpi_id) from kpi_value")
                                .query(String.class)
                                .single())
                .isEqualTo(kpisBefore);
    }

    @Test
    void BR01_concurrentUploadsSameMonthBothVersioned() throws Exception {
        byte[] file = climateFile(28, Map.of());
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            Callable<Response> a = () -> uploadClimate(sara, wh3, file);
            Callable<Response> b = () -> uploadClimate(admin, wh3, file);
            Future<Response> first = pool.submit(a);
            Future<Response> second = pool.submit(b);
            assertThat(first.get().status()).as(first.get().body()).isEqualTo(201);
            assertThat(second.get().status()).as(second.get().body()).isEqualTo(201);
        }
        assertThat(
                        jdbc.sql("select version from upload order by version")
                                .query(Integer.class)
                                .list())
                .containsExactly(1, 2);
        assertThat(count("select count(*) from upload where status = 'ACTIVE'")).isEqualTo(1);
        assertThat(count("select count(*) from kpi_value")).isEqualTo(2);
    }

    @Test
    void BR05_whoMayUpload() {
        byte[] file = climateFile(3, Map.of());

        ApiClient anonymous = new ApiClient(port);
        anonymous.get("/api/me"); // CSRF cookie, as the SPA gets it
        assertThat(code(uploadClimate(anonymous, wh3, file))).isEqualTo("401 NOT_AUTHENTICATED");
        assertThat(code(uploadClimate(signedIn("viewer@acme.test"), wh3, file)))
                .isEqualTo("403 ACCESS_DENIED");
        assertThat(code(uploadClimate(sara, wh5, file))).isEqualTo("403 SITE_NOT_ASSIGNED");
        assertThat(code(uploadClimate(sara, 999_999, file)))
                .isEqualTo("403 SITE_NOT_ASSIGNED"); // no existence leak
        assertThat(code(uploadClimate(sara, wh7, file))).isEqualTo("409 SITE_INACTIVE"); // BR-08
        assertThat(code(upload(sara, wh3, sales, "2026-10", "s.xlsx", file, XLSX)))
                .isEqualTo("409 TEMPLATE_NOT_ASSIGNED");
        assertThat(code(upload(sara, wh3, 999_999, "2026-10", "s.xlsx", file, XLSX)))
                .isEqualTo("404 NOT_FOUND");
        assertThat(uploadClimate(admin, wh5, file).status())
                .isEqualTo(201); // admins: every active site
        assertThat(count("select count(*) from upload")).isEqualTo(1);
    }

    @Test
    void CSRF_missingOnUploadIs403() {
        Response r =
                sara.postFile(
                        "/api/uploads",
                        Map.of(
                                "siteId",
                                String.valueOf(wh3),
                                "templateId",
                                String.valueOf(climate),
                                "month",
                                "2026-10"),
                        "file",
                        "c.xlsx",
                        climateFile(3, Map.of()),
                        XLSX,
                        false);
        assertThat(code(r)).isEqualTo("403 CSRF_INVALID");
    }

    @Test
    void US06_formFieldsChecked() {
        Response empty = sara.postFile("/api/uploads", Map.of(), "file", null, null, XLSX, true);
        assertThat(empty.status()).isEqualTo(400);
        List<String> fields = empty.json("$.errors[*].column");
        assertThat(fields).containsExactly("siteId", "templateId", "month", "file");

        byte[] file = climateFile(3, Map.of());
        assertThat(
                        (String)
                                upload(sara, wh3, climate, "2026-13", "c.xlsx", file, XLSX)
                                        .json("$.errors[0].code"))
                .isEqualTo("INVALID");
        String future = YearMonth.now().plusMonths(2).toString();
        Response r = upload(sara, wh3, climate, future, "c.xlsx", file, XLSX);
        assertThat(r.status()).isEqualTo(400);
        assertThat((String) r.json("$.errors[0].code")).isEqualTo("FUTURE_MONTH"); // D-6
        assertThat(
                        (String)
                                upload(sara, wh3, climate, "2026-10", "c.xlsx", file, XLSX)
                                        .json("$.upload.month"))
                .isEqualTo("2026-10");
    }

    @Test
    void BR02_unreadableFilesAre415WithAReason() {
        Response xls =
                upload(
                        sara,
                        wh3,
                        climate,
                        "2026-10",
                        "old.xls",
                        TestSpreadsheets.xls(),
                        "application/vnd.ms-excel");
        assertThat(code(xls)).isEqualTo("415 UNSUPPORTED_FILE_TYPE");
        assertThat((String) xls.json("$.reason")).isEqualTo("OLD_OR_ENCRYPTED");
        assertThat(
                        (String)
                                upload(
                                                sara,
                                                wh3,
                                                climate,
                                                "2026-10",
                                                "fake.xlsx",
                                                TestSpreadsheets.pdf(),
                                                XLSX)
                                        .json("$.reason"))
                .isEqualTo("WRONG_TYPE");
        byte[] ansi =
                TestSpreadsheets.csv(
                        "Date,Temperature (°C),Humidity (%)\n2026-10-01,20,50\n",
                        false, Charset.forName("windows-1256"));
        assertThat(
                        (String)
                                upload(sara, wh3, climate, "2026-10", "c.csv", ansi, "text/csv")
                                        .json("$.reason"))
                .isEqualTo("BAD_ENCODING");
        assertThat(count("select count(*) from upload")).isZero();
    }

    @Test
    void BR02_over10MbIs413() {
        byte[] big = new byte[10 * 1024 * 1024 + 1];
        assertThat(code(upload(sara, wh3, climate, "2026-10", "big.csv", big, "text/csv")))
                .isEqualTo("413 FILE_TOO_LARGE");
    }

    @Test
    void US06_fileNameIsCleaned() {
        Response r =
                upload(
                        sara,
                        wh3,
                        climate,
                        "2026-10",
                        "C:\\Users\\sara\\oct\u202E.xlsx",
                        climateFile(2, Map.of()),
                        XLSX);
        assertThat((String) r.json("$.upload.fileName")).isEqualTo("oct.xlsx");
    }

    private static String code(Response r) {
        return r.status() + " " + r.json("$.code");
    }
}
