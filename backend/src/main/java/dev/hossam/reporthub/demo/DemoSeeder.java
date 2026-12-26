package dev.hossam.reporthub.demo;

import dev.hossam.reporthub.analytics.application.ThresholdService;
import dev.hossam.reporthub.analytics.application.ThresholdService.ThresholdInput;
import dev.hossam.reporthub.datasets.application.TemplateAdminService;
import dev.hossam.reporthub.datasets.application.TemplateAdminService.TemplateInput;
import dev.hossam.reporthub.datasets.domain.KpiDefinition;
import dev.hossam.reporthub.datasets.domain.Template;
import dev.hossam.reporthub.demo.DemoStory.SiteSpec;
import dev.hossam.reporthub.identity.application.DemoAccounts;
import dev.hossam.reporthub.ingestion.application.UploadService;
import dev.hossam.reporthub.ingestion.application.UploadService.UploadForm;
import dev.hossam.reporthub.ingestion.domain.RowSink;
import dev.hossam.reporthub.shared.security.Roles;
import dev.hossam.reporthub.shared.security.SignedInUser;
import dev.hossam.reporthub.sites.application.CompanySettingsService;
import dev.hossam.reporthub.sites.application.CompanySettingsService.CompanyInput;
import dev.hossam.reporthub.sites.application.SiteAdminService;
import dev.hossam.reporthub.sites.application.SiteAdminService.SiteInput;
import dev.hossam.reporthub.sites.application.SiteQueries;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Profile;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Spec F5 §6 / D-2: on an empty database in the {@code local} or {@code demo} profile, builds the
 * demo company with 24 months of data ending last complete month. Every site-month goes through
 * {@link UploadService#acceptRows}, so KPIs, severities and audit entries come from the real code.
 * Refuses to start when {@code prod} is active, whatever else is set.
 */
@Component
@Profile({"local", "demo"})
@Order(Ordered.LOWEST_PRECEDENCE) // after the first-admin bootstrap
@EnableConfigurationProperties(DemoProperties.class)
class DemoSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoSeeder.class);
    private static final int MONTHS = 24;
    static final String ADMIN_EMAIL = "admin@demo.reporthub.dev";
    static final String UPLOADER_EMAIL = "uploader@demo.reporthub.dev";
    static final String VIEWER_EMAIL = "viewer@demo.reporthub.dev";

    private final Environment environment;
    private final DemoProperties properties;
    private final SiteQueries siteQueries;
    private final SiteAdminService siteAdmin;
    private final CompanySettingsService company;
    private final TemplateAdminService templateAdmin;
    private final DemoAccounts accounts;
    private final UploadService uploads;
    private final ThresholdService thresholds;
    private final Clock clock;
    private final TransactionTemplate tx;

    DemoSeeder(
            Environment environment,
            DemoProperties properties,
            SiteQueries siteQueries,
            SiteAdminService siteAdmin,
            CompanySettingsService company,
            TemplateAdminService templateAdmin,
            DemoAccounts accounts,
            UploadService uploads,
            ThresholdService thresholds,
            Clock clock,
            PlatformTransactionManager transactions) {
        this.environment = environment;
        this.properties = properties;
        this.siteQueries = siteQueries;
        this.siteAdmin = siteAdmin;
        this.company = company;
        this.templateAdmin = templateAdmin;
        this.accounts = accounts;
        this.uploads = uploads;
        this.thresholds = thresholds;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactions);
    }

    /** A signed-in user for the use cases the seeder calls (never a real session). */
    private record Actor(long id, String roleName, Set<Long> siteIds) implements SignedInUser {
        @Override
        public boolean mustChangePassword() {
            return false;
        }
    }

    /** What the setup transaction created. */
    private record Setup(
            Actor admin,
            Actor uploader,
            Template climate,
            Template sales,
            Map<String, Long> warehouses,
            Map<String, Long> branches) {}

    /** The company time zone (the reset runs and is shown in it). */
    java.time.ZoneId zone() {
        return company.zone();
    }

    /** The admin secret must not be the public password (security review H3). */
    static void refuseSharedAdminPassword(DemoProperties properties) {
        if (properties.hasAdminPassword()
                && properties.adminPassword().equals(properties.password())) {
            throw new IllegalStateException(
                    "DEMO_ADMIN_PASSWORD must differ from DEMO_PASSWORD: the latter is public.");
        }
    }

    static void refuseProd(Environment environment) {
        if (environment.acceptsProfiles(Profiles.of("prod"))) {
            throw new IllegalStateException(
                    "The demo seed must never run in prod: remove the local/demo profile.");
        }
    }

    @Override
    public void run(ApplicationArguments args) {
        refuseProd(environment);
        if (!properties.seed()) {
            return;
        }
        if (!properties.hasPassword()) {
            log.warn("Demo seed skipped: set DEMO_PASSWORD (10+ characters) to create demo data.");
            return;
        }
        refuseSharedAdminPassword(properties);
        // the admin's password always matches the configuration (security review H3): its own
        // secret, or a random one; never the public password of an older seed
        if (accounts.alignPassword(
                ADMIN_EMAIL, properties.hasAdminPassword() ? properties.adminPassword() : null)) {
            log.info("Demo admin password set from the configuration; its sessions end.");
        }
        // the public accounts take the password the banner advertises (GET /api/demo), also when
        // DEMO_PASSWORD was rotated after the seed (H4: until now, sign-in failed until the next
        // reset)
        for (String email : List.of(UPLOADER_EMAIL, VIEWER_EMAIL)) {
            if (accounts.alignPassword(email, properties.password())) {
                log.info("Demo account password set from the configuration; its sessions end.");
            }
        }
        Actor system = new Actor(0, Roles.ADMIN, Set.of());
        if (!siteQueries.visibleIds(system).isEmpty()) {
            log.info("Demo seed skipped: the database already has sites.");
            return;
        }
        seed();
    }

    /** Whether this start may seed at all; refuses the public password as the admin's. */
    boolean configured() {
        refuseSharedAdminPassword(properties);
        return properties.seed() && properties.hasPassword();
    }

    void seed() {
        Instant started = clock.instant();
        Setup setup = tx.execute(status -> setUp());
        // BR-07: "last complete month" in the company time zone (set to Africa/Cairo just above)
        YearMonth lastComplete = YearMonth.from(started.atZone(company.zone())).minusMonths(1);
        DemoStory story = new DemoStory(properties.randomSeed(), properties.readingsPerDay());
        int count = 0;
        for (int m = MONTHS - 1; m >= 0; m--) {
            YearMonth month = lastComplete.minusMonths(m);
            for (SiteSpec site : DemoStory.WAREHOUSES) {
                if (month.equals(lastComplete)
                        && DemoStory.MISSING_LAST_MONTH.contains(site.code())) {
                    continue; // BR-13: shows up as "missing"
                }
                boolean uploaderSite = site.code().equals(DemoStory.TWO_VERSIONS);
                Actor by = uploaderSite ? setup.uploader() : setup.admin();
                long siteId = setup.warehouses().get(site.code());
                if (uploaderSite && month.equals(lastComplete.minusMonths(2))) {
                    upload(
                            by,
                            siteId,
                            setup.climate(),
                            month,
                            story.climateRows(site.code(), month, true),
                            story.approximateBytes(month, true),
                            site.code());
                    count++;
                }
                upload(
                        by,
                        siteId,
                        setup.climate(),
                        month,
                        story.climateRows(site.code(), month, false),
                        story.approximateBytes(month, true),
                        site.code());
                count++;
            }
            for (SiteSpec branch : DemoStory.BRANCHES) {
                upload(
                        setup.admin(),
                        setup.branches().get(branch.code()),
                        setup.sales(),
                        month,
                        story.salesRows(branch.code(), month),
                        story.approximateBytes(month, false),
                        branch.code());
                count++;
            }
        }
        log.info(
                "Demo seed done: {} sites, 2 templates, {} uploads, {} readings per day, in {} s",
                DemoStory.WAREHOUSES.size() + DemoStory.BRANCHES.size(),
                count,
                story.readingsPerDay(),
                Duration.between(started, clock.instant()).toSeconds());
    }

    private void upload(
            Actor by,
            long siteId,
            Template template,
            YearMonth month,
            Consumer<RowSink> rows,
            long bytes,
            String siteCode) {
        uploads.acceptRows(
                by,
                new UploadForm(
                        String.valueOf(siteId), String.valueOf(template.id()), month.toString()),
                siteCode.toLowerCase(java.util.Locale.ROOT) + "-" + month + ".xlsx",
                bytes,
                rows);
    }

    /**
     * The admin's own secret; without one a random password nobody knows, so publishing the demo
     * password never grants ADMIN (security review H3).
     */
    private String adminPassword() {
        if (properties.hasAdminPassword()) {
            return properties.adminPassword();
        }
        log.info("Demo admin has a random password: set DEMO_ADMIN_PASSWORD to sign in as admin.");
        byte[] random = new byte[24];
        new java.security.SecureRandom().nextBytes(random);
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(random);
    }

    /** Company, users, sites, templates and thresholds: all or nothing. */
    private Setup setUp() {
        long adminId =
                accounts.create(ADMIN_EMAIL, "Demo Admin", Roles.ADMIN, Set.of(), adminPassword());
        company.update(
                adminId, new CompanyInput("Acme Facilities", "أكمي للمرافق", "Africa/Cairo"));
        Map<String, Long> warehouses = createSites(adminId, DemoStory.WAREHOUSES);
        Map<String, Long> branches = createSites(adminId, DemoStory.BRANCHES);
        Template climate =
                templateAdmin.create(
                        adminId,
                        new TemplateInput(
                                "Climate",
                                "المناخ",
                                DemoStory.climateColumns(),
                                DemoStory.climateKpis(),
                                Set.copyOf(warehouses.values())));
        Template sales =
                templateAdmin.create(
                        adminId,
                        new TemplateInput(
                                "Branch sales",
                                "مبيعات الفروع",
                                DemoStory.salesColumns(),
                                DemoStory.salesKpis(),
                                Set.copyOf(branches.values())));
        long uploaderId =
                accounts.create(
                        UPLOADER_EMAIL,
                        "Sara (demo uploader)",
                        Roles.UPLOADER,
                        Set.of(warehouses.get(DemoStory.TWO_VERSIONS)),
                        properties.password());
        accounts.create(
                VIEWER_EMAIL,
                "Nour (demo viewer)",
                Roles.VIEWER,
                Set.copyOf(warehouses.values()),
                properties.password());
        setThresholds(adminId, List.of(climate, sales));
        return new Setup(
                new Actor(adminId, Roles.ADMIN, Set.of()),
                new Actor(
                        uploaderId, Roles.UPLOADER, Set.of(warehouses.get(DemoStory.TWO_VERSIONS))),
                climate,
                sales,
                warehouses,
                branches);
    }

    private Map<String, Long> createSites(long adminId, List<SiteSpec> specs) {
        Map<String, Long> ids = new LinkedHashMap<>();
        for (SiteSpec s : specs) {
            ids.put(
                    s.code(),
                    siteAdmin
                            .create(
                                    adminId,
                                    new SiteInput(s.code(), s.nameEn(), s.nameAr(), s.city(), true))
                            .id());
        }
        return ids;
    }

    /** Before the uploads, so severities are computed on upload (through F7's real service). */
    private void setThresholds(long adminId, List<Template> templates) {
        for (Template template : templates) {
            for (KpiDefinition kpi : template.kpis()) {
                DemoStory.LIMITS.stream()
                        .filter(l -> l.kpiCode().equals(kpi.code()))
                        .forEach(l ->
                                thresholds.set(
                                        adminId,
                                        kpi.id(),
                                        new ThresholdInput(
                                                l.direction(),
                                                new BigDecimal(l.warning()),
                                                new BigDecimal(l.critical()))));
            }
        }
    }
}
