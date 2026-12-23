package dev.hossam.reporthub.reporting.application;

import dev.hossam.reporthub.analytics.application.Dashboard;
import dev.hossam.reporthub.analytics.application.DashboardService;
import dev.hossam.reporthub.analytics.application.DashboardService.DashboardQuery;
import dev.hossam.reporthub.analytics.application.DashboardService.Outliers;
import dev.hossam.reporthub.analytics.application.KpiAlert;
import dev.hossam.reporthub.analytics.domain.Severity;
import dev.hossam.reporthub.analytics.domain.Threshold;
import dev.hossam.reporthub.datasets.domain.KpiDefinition;
import dev.hossam.reporthub.datasets.domain.Template;
import dev.hossam.reporthub.identity.application.UserNames;
import dev.hossam.reporthub.reporting.domain.ReportFileName;
import dev.hossam.reporthub.reporting.domain.ReportModel;
import dev.hossam.reporthub.reporting.domain.ReportModel.CardRow;
import dev.hossam.reporthub.reporting.domain.ReportModel.Missing;
import dev.hossam.reporthub.reporting.domain.ReportModel.OutlierRow;
import dev.hossam.reporthub.reporting.domain.ReportNumbers;
import dev.hossam.reporthub.reporting.domain.ReportRendering.HtmlWriter;
import dev.hossam.reporthub.reporting.domain.ReportRendering.Pdf;
import dev.hossam.reporthub.reporting.domain.ReportRendering.PdfWriter;
import dev.hossam.reporthub.shared.error.ApiException;
import dev.hossam.reporthub.shared.error.ErrorCode;
import dev.hossam.reporthub.shared.error.FieldProblem;
import dev.hossam.reporthub.shared.security.SignedInUser;
import dev.hossam.reporthub.sites.application.CompanySettingsService;
import dev.hossam.reporthub.sites.application.SiteQueries;
import dev.hossam.reporthub.sites.domain.CompanySettings;
import dev.hossam.reporthub.sites.domain.Site;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * US-12: an A4 PDF of one template, period and set of sites, in Arabic or English. Every number
 * comes from {@link DashboardService} (spec F6 D-1), so the PDF and the dashboard agree, and the
 * same BR-05 rules apply (403 for a site that isn't the user's). Not stored (1.0).
 */
@Service
public class ReportService {

    private static final Logger log = LoggerFactory.getLogger(ReportService.class);

    /** Spec F6 D-4. */
    public static final int MAX_OUTLIERS = 1_000;

    private static final DateTimeFormatter GENERATED =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT);

    private final ReportThrottle throttle;
    private final DashboardService dashboards;
    private final CompanySettingsService company;
    private final SiteQueries sites;
    private final UserNames names;
    private final ReportCharts charts;
    private final HtmlWriter html;
    private final PdfWriter pdf;
    private final Clock clock;
    private final TransactionTemplate snapshot;

    public ReportService(
            ReportThrottle throttle,
            DashboardService dashboards,
            CompanySettingsService company,
            SiteQueries sites,
            UserNames names,
            ReportCharts charts,
            HtmlWriter html,
            PdfWriter pdf,
            Clock clock,
            PlatformTransactionManager transactions) {
        this.throttle = throttle;
        this.dashboards = dashboards;
        this.company = company;
        this.sites = sites;
        this.names = names;
        this.charts = charts;
        this.html = html;
        this.pdf = pdf;
        this.clock = clock;
        // security review (H1): summary, charts and outliers from one consistent snapshot, so an
        // upload landing in between can't make them disagree; rendering happens after, outside it
        this.snapshot = new TransactionTemplate(transactions);
        this.snapshot.setReadOnly(true);
        this.snapshot.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
    }

    /** The request as sent (contract {@code ReportRequest}). */
    public record ReportRequest(
            Long templateId, String from, String to, List<Long> siteIds, String lang) {}

    public record Report(byte[] pdf, String fileName, int pages) {}

    /**
     * @throws ApiException 429 REPORT_IN_PROGRESS, 400 VALIDATION_FAILED, 404, 403
     *     SITE_NOT_ASSIGNED (the dashboard's rules)
     */
    public Report generate(SignedInUser user, ReportRequest request) {
        String lang = lang(request.lang());
        try (ReportThrottle.Permit permit =
                throttle.tryEnter(user.id())
                        .orElseThrow(() ->
                                new ApiException(
                                        ErrorCode.REPORT_IN_PROGRESS,
                                        "A report is already being prepared."))) {
            Instant started = clock.instant();
            Built built = snapshot.execute(status -> build(user, request, lang));
            ReportModel model = built.model();
            Dashboard d = built.dashboard();
            Pdf rendered = pdf.write(html.write(model));
            log.info(
                    "Report rendered: user {}, template {}, {}..{}, {} sites, {} pages, {} bytes, {} ms",
                    user.id(),
                    request.templateId(),
                    model.from(),
                    model.to(),
                    d.siteIds().size(),
                    rendered.pages(),
                    rendered.bytes().length,
                    Duration.between(started, clock.instant()).toMillis());
            return new Report(
                    rendered.bytes(),
                    ReportFileName.of(
                            d.template().nameEn(), d.period().from(), d.period().to(), lang),
                    rendered.pages());
        }
    }

    /** The model and the dashboard it was built from (the file name needs the period). */
    private record Built(ReportModel model, Dashboard dashboard) {}

    /** The XHTML a PDF would be rendered from (for tests: dir, escaping, numbers). */
    String html(SignedInUser user, ReportRequest request) {
        String lang = lang(request.lang());
        return html.write(snapshot.execute(status -> build(user, request, lang)).model());
    }

    private Built build(SignedInUser user, ReportRequest request, String lang) {
        Dashboard d =
                dashboards.get(
                        user,
                        new DashboardQuery(
                                request.templateId(),
                                request.from(),
                                request.to(),
                                request.siteIds()));
        Outliers outliers = dashboards.outliers(d, MAX_OUTLIERS);
        Map<String, String> text = text(lang);
        boolean ar = "ar".equals(lang);
        CompanySettings settings = company.get();
        Template template = d.template();
        Map<Long, KpiDefinition> kpis =
                template.kpis().stream()
                        .collect(Collectors.toMap(KpiDefinition::id, Function.identity()));
        Map<Long, Threshold> thresholds = new HashMap<>();
        d.kpis().forEach(c -> thresholds.put(c.kpi().id(), c.threshold()));

        Set<Long> named = new java.util.HashSet<>(d.siteIds());
        outliers.items().forEach(a -> named.add(a.siteId()));
        Map<Long, Site> siteById =
                sites.byIds(named).stream().collect(Collectors.toMap(Site::id, s -> s));
        Function<Long, String> siteName =
                id -> {
                    Site s = siteById.get(id);
                    return s == null ? "#" + id : s.code() + " · " + (ar ? s.nameAr() : s.nameEn());
                };

        List<CardRow> cards = new ArrayList<>();
        for (Dashboard.Card c : d.kpis()) {
            cards.add(
                    new CardRow(
                            name(c.kpi(), ar),
                            c.value() == null
                                    ? null
                                    : ReportNumbers.withUnit(c.value(), c.kpi().unit()),
                            c.severity().name(),
                            text.get("severity." + c.severity().name())));
        }

        List<KpiAlert> sorted = new ArrayList<>(outliers.items());
        // spec F6 BR-06: critical first, then newest month, then site code
        sorted.sort(
                Comparator.comparing((KpiAlert a) -> a.severity() == Severity.CRITICAL ? 0 : 1)
                        .thenComparing(KpiAlert::month, Comparator.reverseOrder())
                        .thenComparing(a ->
                                siteById.containsKey(a.siteId())
                                        ? siteById.get(a.siteId()).code()
                                        : "")
                        .thenComparing(KpiAlert::kpiId));
        List<OutlierRow> rows = new ArrayList<>();
        for (KpiAlert a : sorted) {
            KpiDefinition kpi = kpis.get(a.kpiId());
            rows.add(
                    new OutlierRow(
                            siteName.apply(a.siteId()),
                            a.month().toString(),
                            kpi == null ? a.kpiCode() : name(kpi, ar),
                            ReportNumbers.withUnit(a.value(), kpi == null ? null : kpi.unit()),
                            limit(thresholds.get(a.kpiId()), a.severity(), kpi),
                            limitWords(thresholds.get(a.kpiId()), text),
                            a.severity().name(),
                            text.get("severity." + a.severity().name())));
        }

        boolean allSites = request.siteIds() == null || request.siteIds().isEmpty();
        String siteText =
                allSites
                        ? text.get("pdf.allSites").formatted(d.siteIds().size())
                        : d.siteIds().stream()
                                .map(siteName)
                                .collect(Collectors.joining(ar ? "، " : ", "));
        String by = names.of(Set.of(user.id())).getOrDefault(user.id(), "");
        String generated =
                text.get("pdf.generatedOn")
                        .formatted(GENERATED.format(clock.instant().atZone(company.zone())), by);
        Missing missing =
                d.missing() == null
                        ? null
                        : new Missing(
                                d.missing().month().toString(),
                                d.missing().siteIds().stream().map(siteName).toList());
        String note =
                outliers.total() > rows.size()
                        ? text.get("pdf.outliersShown")
                                .formatted(
                                        ReportNumbers.format(
                                                java.math.BigDecimal.valueOf(rows.size())),
                                        ReportNumbers.format(
                                                java.math.BigDecimal.valueOf(outliers.total())))
                        : null;
        boolean noData = d.kpis().stream().allMatch(c -> c.value() == null);
        ReportModel model =
                new ReportModel(
                        lang,
                        text,
                        ar ? settings.nameAr() : settings.nameEn(),
                        logo(),
                        ar ? template.nameAr() : template.nameEn(),
                        d.period().from().toString(),
                        d.period().to().toString(),
                        siteText,
                        generated,
                        noData,
                        cards,
                        charts.charts(d, lang, siteById),
                        rows,
                        outliers.total(),
                        note,
                        missing);
        return new Built(model, d);
    }

    private String logo() {
        return company.companyLogo()
                .map(l ->
                        "data:"
                                + l.contentType()
                                + ";base64,"
                                + Base64.getEncoder().encodeToString(l.bytes()))
                .orElse(null);
    }

    /** The limit the value reached (BR-06, inclusive): number + unit, shown LTR. */
    private static String limit(Threshold t, Severity severity, KpiDefinition kpi) {
        if (t == null) {
            return "";
        }
        var value = severity == Severity.CRITICAL ? t.critical() : t.warning();
        return ReportNumbers.withUnit(value, kpi == null ? null : kpi.unit());
    }

    /**
     * "or more" / "or less" in words: the bundled fonts have no "≥" glyph, words read the same in
     * black and white, and they stay outside the LTR number so Arabic keeps its order.
     */
    private static String limitWords(Threshold t, Map<String, String> text) {
        if (t == null) {
            return "";
        }
        return text.get(t.direction() == Threshold.Direction.ABOVE ? "pdf.orMore" : "pdf.orLess");
    }

    private static String name(KpiDefinition kpi, boolean ar) {
        return ar ? kpi.nameAr() : kpi.nameEn();
    }

    private static String lang(String raw) {
        if (raw == null || raw.isBlank()) {
            throw invalidLang("REQUIRED", "Choose the report language.");
        }
        String lang = raw.strip();
        if (!lang.equals("en") && !lang.equals("ar")) {
            throw invalidLang("INVALID", "Use en or ar.");
        }
        return lang;
    }

    private static ApiException invalidLang(String code, String message) {
        return new ApiException(
                ErrorCode.VALIDATION_FAILED,
                "Some fields are invalid.",
                List.of(new FieldProblem("lang", code, message)));
    }

    /** Java reads properties bundles as UTF-8 (Java 9+), so Arabic needs no escapes. */
    private static Map<String, String> text(String lang) {
        ResourceBundle bundle =
                ResourceBundle.getBundle("reports.report", Locale.forLanguageTag(lang));
        Map<String, String> text = new LinkedHashMap<>();
        bundle.keySet().forEach(k -> text.put(k, bundle.getString(k)));
        return text;
    }
}
