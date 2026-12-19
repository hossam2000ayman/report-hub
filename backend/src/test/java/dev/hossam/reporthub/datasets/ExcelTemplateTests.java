package dev.hossam.reporthub.datasets;

import static org.assertj.core.api.Assertions.assertThat;

import dev.hossam.reporthub.ApiClient;
import dev.hossam.reporthub.TestDatabase;
import dev.hossam.reporthub.TestcontainersConfiguration;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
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
import tools.jackson.databind.json.JsonMapper;

/** Spec F3 §2 "Empty Excel template" (US-05, D-11) read back with POI. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class ExcelTemplateTests {

    private static final String PASSWORD = "correct-horse-1";

    @Value("${local.server.port}")
    int port;

    @Autowired JdbcClient jdbc;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired JsonMapper json;

    private ApiClient viewer;
    private long templateId;

    @BeforeEach
    void climateTemplate() {
        TestDatabase.deleteUsersAndSites(jdbc);
        for (String role : List.of("ADMIN", "VIEWER")) {
            jdbc.sql(
                            "insert into app_user (email, password_hash, display_name, role,"
                                    + " must_change_password) values (?, ?, ?, ?, false)")
                    .params(
                            role.toLowerCase() + "@acme.test",
                            passwordEncoder.encode(PASSWORD),
                            role,
                            role)
                    .update();
        }
        ApiClient admin = new ApiClient(port);
        admin.signIn("admin@acme.test", PASSWORD);
        String body =
                json.writeValueAsString(
                        Map.of(
                                "nameEn", "Climate / Warehouses",
                                "nameAr", "المناخ",
                                "columns",
                                        List.of(
                                                column("reading_date", "Date", "التاريخ", "DATE"),
                                                column(
                                                        "temperature_c",
                                                        "Temperature (°C)",
                                                        "درجة الحرارة (°م)",
                                                        "NUMBER"),
                                                column("notes", "Notes", "ملاحظات", "TEXT")),
                                "kpis", List.of(),
                                "siteIds", List.of()));
        templateId = admin.post("/api/templates", body).<Integer>json("$.id").longValue();
        viewer = new ApiClient(port);
        viewer.signIn("viewer@acme.test", PASSWORD);
    }

    private static Map<String, Object> column(String key, String en, String ar, String type) {
        return Map.of("key", key, "headerEn", en, "headerAr", ar, "type", type, "required", true);
    }

    private XSSFWorkbook download(String lang) throws IOException {
        byte[] bytes =
                viewer.getBytes("/api/templates/" + templateId + "/excel-template?lang=" + lang);
        return new XSSFWorkbook(new ByteArrayInputStream(bytes));
    }

    private static List<String> headers(Sheet sheet) {
        List<String> headers = new ArrayList<>();
        for (Cell cell : sheet.getRow(0)) {
            headers.add(cell.getStringCellValue());
        }
        return headers;
    }

    @Test
    void US05_englishHeadersInRow1Only() throws IOException {
        try (XSSFWorkbook workbook = download("en")) {
            Sheet sheet = workbook.getSheetAt(0);

            assertThat(workbook.getNumberOfSheets()).isEqualTo(1);
            assertThat(headers(sheet)).containsExactly("Date", "Temperature (°C)", "Notes");
            assertThat(sheet.getLastRowNum()).isZero(); // BR-02: headers in row 1, nothing else
            assertThat(sheet.isRightToLeft()).isFalse();
            assertThat(sheet.getPaneInformation().isFreezePane()).isTrue();
        }
    }

    @Test
    void US05_arabicHeadersAndRightToLeftSheet() throws IOException {
        try (XSSFWorkbook workbook = download("ar")) {
            Sheet sheet = workbook.getSheetAt(0);

            assertThat(headers(sheet)).containsExactly("التاريخ", "درجة الحرارة (°م)", "ملاحظات");
            assertThat(sheet.isRightToLeft()).isTrue();
        }
    }

    /** Threat model (formula injection): headers are plain strings, never formulas. */
    @Test
    void US05_headersAreStringCellsAndBold() throws IOException {
        try (XSSFWorkbook workbook = download("en")) {
            Row header = workbook.getSheetAt(0).getRow(0);

            for (Cell cell : header) {
                assertThat(cell.getCellType()).isEqualTo(CellType.STRING);
                assertThat(workbook.getFontAt(cell.getCellStyle().getFontIndex()).getBold())
                        .isTrue();
            }
        }
    }

    /** TEXT columns keep leading zeros (00123); DATE columns show yyyy-mm-dd. */
    @Test
    void US05_columnFormatsFollowTheTypes() throws IOException {
        try (XSSFWorkbook workbook = download("en")) {
            Sheet sheet = workbook.getSheetAt(0);

            assertThat(sheet.getColumnStyle(0).getDataFormatString()).isEqualTo("yyyy-mm-dd");
            assertThat(sheet.getColumnStyle(2).getDataFormatString()).isEqualTo("@");
            assertThat(sheet.getColumnWidth(1)).isGreaterThan(sheet.getColumnWidth(2));
        }
    }

    @Test
    void US05_safeFileNameAndXlsxType() {
        var response = viewer.get("/api/templates/" + templateId + "/excel-template");

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.headers().getContentType())
                .hasToString("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        assertThat(response.headers().getFirst(HttpHeaders.CONTENT_DISPOSITION))
                .startsWith("attachment")
                .contains("template-" + templateId + "-climate-warehouses.xlsx");
    }

    @Test
    void US05_unknownTemplateIs404AndBadLanguageIs400() {
        assertThat(viewer.get("/api/templates/999999/excel-template").status()).isEqualTo(404);
        var badLang = viewer.get("/api/templates/" + templateId + "/excel-template?lang=fr");
        assertThat(badLang.status()).isEqualTo(400);
        assertThat(badLang.<String>json("$.errors[0].column")).isEqualTo("lang");
    }
}
