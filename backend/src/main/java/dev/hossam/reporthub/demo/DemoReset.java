package dev.hossam.reporthub.demo;

import dev.hossam.reporthub.audit.application.AuditService;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * NFR-06: the public demo goes back to its seed every night (default 03:00, Cairo), so whatever
 * visitors uploaded or changed during the day is gone. Only in the demo profile, never local (it
 * would wipe a developer's data) and never prod (refused like the seeder). Everyone is signed out
 * (sessions are emptied too).
 */
@Component
@Profile("demo")
class DemoReset implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(DemoReset.class);

    /** Kept: the schema history, and the one company row V1 creates (the seed fills it in). */
    private static final List<String> KEEP = List.of("flyway_schema_history", "company_settings");

    /** How old the data may be when the app starts. */
    private static final Duration MAX_AGE = Duration.ofHours(24);

    private final Environment environment;
    private final DemoSeeder seeder;
    private final JdbcClient jdbc;
    private final AuditService audit;
    private final Clock clock;
    private final TransactionTemplate tx;
    private volatile boolean running;

    DemoReset(
            Environment environment,
            DemoSeeder seeder,
            JdbcClient jdbc,
            AuditService audit,
            Clock clock,
            PlatformTransactionManager transactions) {
        this.environment = environment;
        this.seeder = seeder;
        this.jdbc = jdbc;
        this.audit = audit;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactions);
    }

    /** Scheduling is switched on with the demo profile only. */
    @Configuration
    @Profile("demo")
    @EnableScheduling
    static class Schedule {}

    @Scheduled(
            cron = "${reporthub.demo.reset-cron:0 0 3 * * *}",
            zone = "${reporthub.demo.reset-zone:Africa/Cairo}")
    void nightly() {
        resetNow();
    }

    /**
     * D4 (ADR-012): a free host sleeps without visitors and misses the nightly run, so the demo is
     * also reset at start-up when its data is more than a day old. The first phase, so the web
     * server opens only afterwards and no visitor sees a half-filled demo.
     */
    @Override
    public void start() {
        resetIfStale();
        running = true;
    }

    @Override
    public void stop() {
        running = false;
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public int getPhase() {
        return 0; // the web server starts in one of the last phases
    }

    void resetIfStale() {
        DemoSeeder.refuseProd(environment);
        if (!seeder.configured()) {
            return;
        }
        // the last reset or, before the first one, the seed itself (it writes the first entries)
        Instant seededAt =
                jdbc
                        .sql(
                                "select coalesce(max(at) filter (where action = 'DEMO_RESET'), min(at))"
                                        + " as seeded_at from audit_log")
                        .query((rs, row) -> rs.getTimestamp("seeded_at"))
                        .list()
                        .stream()
                        .filter(Objects::nonNull)
                        .map(Timestamp::toInstant)
                        .findFirst()
                        .orElse(null);
        if (seededAt == null || seededAt.isAfter(clock.instant().minus(MAX_AGE))) {
            return; // empty (the seeder fills it later in the start-up) or recent
        }
        log.info("Demo data is from {}: resetting it before the web server opens", seededAt);
        reset("start-up reset");
    }

    void resetNow() {
        reset("nightly reset");
    }

    private synchronized void reset(String source) {
        DemoSeeder.refuseProd(environment);
        Instant started = clock.instant();
        wipe();
        seeder.seed();
        tx.executeWithoutResult(
                status -> audit.record(null, "DEMO_RESET", "DEMO", null, Map.of("source", source)));
        log.info("Demo reset done in {} s", Duration.between(started, clock.instant()).toSeconds());
    }

    /**
     * Every table of this schema but {@link #KEEP}, in one TRUNCATE statement (atomic on its own);
     * table names come from the catalog, never from input.
     */
    void wipe() {
        List<String> tables =
                jdbc
                        .sql(
                                "select tablename from pg_tables where schemaname = current_schema()"
                                        + " order by tablename")
                        .query(String.class)
                        .list()
                        .stream()
                        .filter(t -> !KEEP.contains(t))
                        .toList();
        String quoted =
                tables.stream()
                        .map(t -> "\"" + t.replace("\"", "\"\"") + "\"")
                        .collect(Collectors.joining(", "));
        jdbc.sql("truncate table " + quoted + " restart identity cascade").update();
        jdbc.sql(
                        "update company_settings set logo = null, logo_content_type = null,"
                                + " timezone = 'Africa/Cairo' where id = 1")
                .update();
    }
}
