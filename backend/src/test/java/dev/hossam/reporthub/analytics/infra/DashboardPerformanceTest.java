package dev.hossam.reporthub.analytics.infra;

import static org.assertj.core.api.Assertions.assertThat;

import dev.hossam.reporthub.TestcontainersConfiguration;
import dev.hossam.reporthub.analytics.application.Dashboard;
import dev.hossam.reporthub.analytics.application.DashboardService;
import dev.hossam.reporthub.analytics.application.DashboardService.DashboardQuery;
import dev.hossam.reporthub.shared.security.Roles;
import dev.hossam.reporthub.shared.security.SignedInUser;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.YearMonth;
import java.util.Arrays;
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
 * NFR-01 (spec F5 §8): the full demo seed, 13 warehouses × 24 months × ~3,000 readings, sent
 * through the real upload path, then the dashboard for 24 months and all sites, timed warm. Runs in
 * {@code ./gradlew performanceTest} (part of {@code check}), not in the normal test task.
 */
@Tag("performance")
@SpringBootTest(properties = "reporthub.demo.password=demo-password-123")
@ActiveProfiles({"test", "demo"})
@Import(TestcontainersConfiguration.class)
class DashboardPerformanceTest {

    private static final Duration SERVER_BUDGET = Duration.ofMillis(200);
    private static final Duration SEED_BUDGET = Duration.ofMinutes(2);

    @Autowired DashboardService dashboard;
    @Autowired JdbcClient jdbc;

    private record Admin(long id, String roleName, Set<Long> siteIds) implements SignedInUser {
        @Override
        public boolean mustChangePassword() {
            return false;
        }
    }

    @Test
    void NFR01_dashboardOnSeededDataUnder200msServerSide() {
        long rows = jdbc.sql("select count(*) from data_row").query(Long.class).single();
        List<Timestamp> span =
                jdbc.sql("select min(uploaded_at), max(uploaded_at) from upload")
                        .query((rs, n) -> List.of(rs.getTimestamp(1), rs.getTimestamp(2)))
                        .single();
        Duration seed = Duration.between(span.get(0).toInstant(), span.get(1).toInstant());
        System.out.printf("Demo seed: %,d rows stored in %d s%n", rows, seed.toSeconds());
        assertThat(rows).isGreaterThan(900_000); // spec F5 §6: ≈ 936,000
        assertThat(seed).isLessThan(SEED_BUDGET);

        long climate =
                jdbc.sql("select id from dataset_template where name_en = 'Climate'")
                        .query(Long.class)
                        .single();
        YearMonth to =
                jdbc.sql("select max(period_month) from upload")
                        .query((rs, n) -> YearMonth.from(rs.getDate(1).toLocalDate()))
                        .single();
        DashboardQuery query =
                new DashboardQuery(
                        climate, to.minusMonths(23).toString(), to.toString(), List.of());
        Admin admin = new Admin(0, Roles.ADMIN, Set.of());

        for (int i = 0; i < 5; i++) {
            dashboard.get(admin, query); // warm up: JIT, connection pool, PostgreSQL caches
        }
        long[] nanos = new long[15];
        Dashboard result = null;
        for (int i = 0; i < nanos.length; i++) {
            long start = System.nanoTime();
            result = dashboard.get(admin, query);
            nanos[i] = System.nanoTime() - start;
        }
        Arrays.sort(nanos);
        Duration median = Duration.ofNanos(nanos[nanos.length / 2]);
        Duration worst = Duration.ofNanos(nanos[nanos.length - 1]);
        System.out.printf(
                "Dashboard, 24 months × %d sites: median %d ms, worst %d ms (%d trend points, %d bars,"
                        + " %d alerts of %d)%n",
                result.siteIds().size(),
                median.toMillis(),
                worst.toMillis(),
                result.trend().size(),
                result.bySite().size(),
                result.alerts().size(),
                result.totalAlerts());
        explain(climate, result, to);

        assertThat(result.trend()).hasSize(24 * 5); // 5 KPIs, every month has data
        assertThat(median).isLessThan(SERVER_BUDGET);
    }

    /** EXPLAIN ANALYZE of the two dashboard queries, printed for the PR (spec F5 §8). */
    private void explain(long templateId, Dashboard d, YearMonth to) {
        Long[] kpis = d.template().kpis().stream().map(k -> k.id()).toArray(Long[]::new);
        Long[] sites = d.siteIds().toArray(Long[]::new);
        Date from = Date.valueOf(to.minusMonths(23).atDay(1));
        Date until = Date.valueOf(to.atDay(1));
        for (String sql : List.of(JdbcDashboardRepository.TOTALS, JdbcDashboardRepository.ALERTS)) {
            Object[] params =
                    sql.contains("limit")
                            ? new Object[] {kpis, sites, from, until, 200}
                            : new Object[] {kpis, sites, from, until};
            List<String> plan =
                    jdbc.sql("explain (analyze, buffers) " + sql)
                            .params(params)
                            .query(String.class)
                            .list();
            System.out.println("---- EXPLAIN ANALYZE (template " + templateId + ")");
            plan.forEach(System.out::println);
        }
    }
}
