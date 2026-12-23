package dev.hossam.reporthub.reporting;

import static org.assertj.core.api.Assertions.assertThat;

import dev.hossam.reporthub.TestcontainersConfiguration;
import dev.hossam.reporthub.reporting.application.ReportService;
import dev.hossam.reporthub.reporting.application.ReportService.Report;
import dev.hossam.reporthub.reporting.application.ReportService.ReportRequest;
import dev.hossam.reporthub.shared.security.Roles;
import dev.hossam.reporthub.shared.security.SignedInUser;
import java.time.Duration;
import java.time.YearMonth;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

/**
 * Spec F6 D-5 (ADR-005: "measure Batik's memory"): the biggest demo report, 24 months of all 13
 * warehouses with 5 KPIs and 10 charts, in both languages, inside {@code memoryTest}'s 384 MB heap.
 * The seed uses 4 readings a day: the report reads only KPI values, so it is the same size.
 */
@Tag("memory")
@SpringBootTest(
        properties = {
            "reporthub.demo.password=demo-password-123",
            "reporthub.demo.readings-per-day=4"
        })
@ActiveProfiles({"test", "demo"})
@Import(TestcontainersConfiguration.class)
class ReportMemoryTest {

    private static final Duration BUDGET = Duration.ofSeconds(20);

    @Autowired ReportService reports;
    @Autowired JdbcClient jdbc;

    private record Admin(long id, String roleName, Set<Long> siteIds) implements SignedInUser {
        @Override
        public boolean mustChangePassword() {
            return false;
        }
    }

    @Test
    void NFR03_fullDemoReportUnder384mHeap() {
        long template =
                jdbc.sql("select id from dataset_template where name_en = 'Climate'")
                        .query(Long.class)
                        .single();
        long admin =
                jdbc.sql("select id from app_user where role = 'ADMIN' order by id limit 1")
                        .query(Long.class)
                        .single();
        YearMonth to =
                jdbc.sql("select max(period_month) from upload")
                        .query((rs, n) -> YearMonth.from(rs.getDate(1).toLocalDate()))
                        .single();
        Runtime runtime = Runtime.getRuntime();
        for (String lang : List.of("ar", "en")) {
            long start = System.nanoTime();
            Report report =
                    reports.generate(
                            new Admin(admin, Roles.ADMIN, Set.of()),
                            new ReportRequest(
                                    template,
                                    to.minusMonths(23).toString(),
                                    to.toString(),
                                    List.of(),
                                    lang));
            Duration took = Duration.ofNanos(System.nanoTime() - start);
            System.out.printf(
                    "Report %s: %d pages, %,d bytes, %d ms, max heap %d MB, used now %d MB%n",
                    lang,
                    report.pages(),
                    report.pdf().length,
                    took.toMillis(),
                    runtime.maxMemory() / (1024 * 1024),
                    (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024));
            assertThat(report.pages()).isGreaterThan(2);
            assertThat(took).isLessThan(BUDGET);
        }
        assertThat(runtime.maxMemory()).isLessThanOrEqualTo(400L * 1024 * 1024); // really -Xmx384m
    }
}
