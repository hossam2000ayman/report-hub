package dev.hossam.reporthub.analytics.application;

import dev.hossam.reporthub.analytics.application.Dashboard.Bar;
import dev.hossam.reporthub.analytics.application.Dashboard.Card;
import dev.hossam.reporthub.analytics.application.Dashboard.Missing;
import dev.hossam.reporthub.analytics.application.Dashboard.Point;
import dev.hossam.reporthub.analytics.domain.DashboardRepository;
import dev.hossam.reporthub.analytics.domain.DashboardRepository.Alerts;
import dev.hossam.reporthub.analytics.domain.DashboardRepository.Group;
import dev.hossam.reporthub.analytics.domain.DashboardRepository.Level;
import dev.hossam.reporthub.analytics.domain.KpiRollup;
import dev.hossam.reporthub.analytics.domain.KpiValueRepository;
import dev.hossam.reporthub.analytics.domain.MissingUploads;
import dev.hossam.reporthub.analytics.domain.Period;
import dev.hossam.reporthub.analytics.domain.Period.InvalidPeriodException;
import dev.hossam.reporthub.analytics.domain.Severity;
import dev.hossam.reporthub.analytics.domain.Threshold;
import dev.hossam.reporthub.datasets.application.TemplateQueries;
import dev.hossam.reporthub.datasets.domain.KpiDefinition;
import dev.hossam.reporthub.datasets.domain.Template;
import dev.hossam.reporthub.shared.error.ApiException;
import dev.hossam.reporthub.shared.error.ErrorCode;
import dev.hossam.reporthub.shared.error.FieldProblem;
import dev.hossam.reporthub.shared.security.Roles;
import dev.hossam.reporthub.shared.security.SignedInUser;
import dev.hossam.reporthub.sites.application.CompanySettingsService;
import dev.hossam.reporthub.sites.application.SiteQueries;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * US-09…US-11: the dashboard for one template, period and set of sites. BR-05: the sites asked for
 * must be the user's (403 otherwise) and every query is limited to them. Numbers are rolled up from
 * the stored parts by {@link KpiRollup} (spec F5 D-1), severities judged on the rolled-up value
 * (BR-06). Used by the dashboard API and by the PDF report (F6).
 */
@Service
public class DashboardService {

    /** Spec F5 D-4: the panel shows the newest 200; the PDF has the full outlier table. */
    public static final int MAX_ALERTS = 200;

    /** Bounds the request (and the SQL array) whatever a client sends. */
    public static final int MAX_SITE_IDS = 1_000;

    private final TemplateQueries templates;
    private final SiteQueries sites;
    private final CompanySettingsService company;
    private final DashboardRepository dashboard;
    private final KpiValueRepository values;
    private final UploadRows uploads;
    private final Clock clock;

    public DashboardService(
            TemplateQueries templates,
            SiteQueries sites,
            CompanySettingsService company,
            DashboardRepository dashboard,
            KpiValueRepository values,
            UploadRows uploads,
            Clock clock) {
        this.templates = templates;
        this.sites = sites;
        this.company = company;
        this.dashboard = dashboard;
        this.values = values;
        this.uploads = uploads;
        this.clock = clock;
    }

    /**
     * The filters as sent.
     *
     * @param siteIds empty or null = every site the user may see
     */
    public record DashboardQuery(Long templateId, String from, String to, List<Long> siteIds) {}

    /**
     * @throws ApiException 400 VALIDATION_FAILED (fields {@code templateId}, {@code from}, {@code
     *     to}, {@code siteIds}), 404 NOT_FOUND (template), 403 SITE_NOT_ASSIGNED
     */
    @Transactional(readOnly = true)
    public Dashboard get(SignedInUser user, DashboardQuery query) {
        YearMonth currentMonth = MissingUploads.currentMonth(clock.instant(), company.zone());
        List<Long> requested = query.siteIds() == null ? List.of() : query.siteIds();
        Period period = validate(query, requested, currentMonth);
        Template template = templates.find(query.templateId());
        List<Long> siteIds = effectiveSites(user, requested);

        List<KpiDefinition> kpis = template.kpis();
        List<Long> kpiIds = kpis.stream().map(KpiDefinition::id).toList();
        Map<Long, Threshold> thresholds = values.thresholds(kpiIds);
        List<Group> groups = dashboard.totals(kpiIds, siteIds, period);
        Alerts alerts = dashboard.alerts(kpiIds, siteIds, period, MAX_ALERTS);

        return new Dashboard(
                template,
                period,
                siteIds,
                cards(kpis, groups, thresholds),
                points(kpis, groups, thresholds),
                bars(kpis, groups, thresholds),
                alerts(kpis, alerts),
                alerts.total(),
                missing(template, siteIds, period, currentMonth));
    }

    /** The first {@code limit} outliers of a dashboard and how many there are in all (spec F6). */
    public record Outliers(List<KpiAlert> items, long total) {}

    /**
     * Spec F6 BR-06 / D-4: the PDF's outlier table, for the same template, period and effective
     * sites as {@code dashboard} (BR-05 was applied when it was built): CRITICAL first, then
     * newest.
     */
    @Transactional(readOnly = true)
    public Outliers outliers(Dashboard dashboard, int limit) {
        List<KpiDefinition> kpis = dashboard.template().kpis();
        Alerts found =
                this.dashboard.outliers(
                        kpis.stream().map(KpiDefinition::id).toList(),
                        dashboard.siteIds(),
                        dashboard.period(),
                        limit);
        return new Outliers(alerts(kpis, found), found.total());
    }

    private static Period validate(
            DashboardQuery query, List<Long> requested, YearMonth currentMonth) {
        List<FieldProblem> problems = new ArrayList<>();
        if (query.templateId() == null) {
            problems.add(new FieldProblem("templateId", "REQUIRED", "Choose a template."));
        }
        Period period = null;
        try {
            period = Period.parse(query.from(), query.to(), currentMonth);
        } catch (InvalidPeriodException e) {
            e.violations()
                    .forEach(v ->
                            problems.add(new FieldProblem(v.field(), v.code(), message(v.code()))));
        }
        if (requested.size() > MAX_SITE_IDS) {
            problems.add(new FieldProblem("siteIds", "TOO_MANY", "At most 1,000 sites."));
        }
        if (!problems.isEmpty()) {
            throw new ApiException(
                    ErrorCode.VALIDATION_FAILED, "Some parameters are invalid.", problems);
        }
        return period;
    }

    private static String message(String code) {
        return switch (code) {
            case "REQUIRED" -> "This field is required.";
            case "FROM_AFTER_TO" -> "The start month is after the end month.";
            case "PERIOD_TOO_LONG" -> "Choose a period of 36 months or less.";
            case "FUTURE_MONTH" -> "A future month can't be shown.";
            default -> "Use the format 2026-10.";
        };
    }

    /** BR-05: requested ∩ visible; asking for a site that isn't the user's is refused. */
    private List<Long> effectiveSites(SignedInUser user, List<Long> requested) {
        Set<Long> visible = sites.visibleIds(user);
        if (requested.isEmpty()) {
            return new TreeSet<>(visible).stream().toList();
        }
        Set<Long> wanted = new LinkedHashSet<>(requested);
        if (!visible.containsAll(wanted)) {
            if (Roles.ADMIN.equals(user.roleName())) {
                throw new ApiException(
                        ErrorCode.VALIDATION_FAILED,
                        "Some parameters are invalid.",
                        List.of(new FieldProblem("siteIds", "UNKNOWN_ID", "Unknown site.")));
            }
            // an unknown id looks the same as someone else's site: ids can't be probed
            throw new ApiException(ErrorCode.SITE_NOT_ASSIGNED, "You can only see your own sites.");
        }
        return new TreeSet<>(wanted).stream().toList();
    }

    private static List<Card> cards(
            List<KpiDefinition> kpis, List<Group> groups, Map<Long, Threshold> thresholds) {
        Map<Long, Group> byKpi = new HashMap<>();
        groups.stream().filter(g -> g.level() == Level.KPI).forEach(g -> byKpi.put(g.kpiId(), g));
        List<Card> cards = new ArrayList<>();
        for (KpiDefinition kpi : kpis) {
            Group group = byKpi.get(kpi.id());
            Threshold threshold = thresholds.get(kpi.id());
            BigDecimal value =
                    group == null
                            ? null
                            : KpiRollup.value(kpi.aggregation(), group.totals()).orElse(null);
            Severity severity = value == null ? Severity.OK : Severity.of(value, threshold);
            cards.add(new Card(kpi, value, severity, threshold));
        }
        return cards;
    }

    private static List<Point> points(
            List<KpiDefinition> kpis, List<Group> groups, Map<Long, Threshold> thresholds) {
        List<Point> points = new ArrayList<>();
        for (KpiDefinition kpi : kpis) {
            groups.stream()
                    .filter(g -> g.level() == Level.KPI_MONTH && g.kpiId() == kpi.id())
                    .sorted(Comparator.comparing(Group::month))
                    .forEach(g ->
                            KpiRollup.value(kpi.aggregation(), g.totals())
                                    .ifPresent(v ->
                                            points.add(
                                                    new Point(
                                                            kpi.id(),
                                                            g.month(),
                                                            v,
                                                            Severity.of(
                                                                    v,
                                                                    thresholds.get(kpi.id()))))));
        }
        return points;
    }

    private static List<Bar> bars(
            List<KpiDefinition> kpis, List<Group> groups, Map<Long, Threshold> thresholds) {
        List<Bar> bars = new ArrayList<>();
        for (KpiDefinition kpi : kpis) {
            groups.stream()
                    .filter(g -> g.level() == Level.KPI_SITE && g.kpiId() == kpi.id())
                    .sorted(Comparator.comparing(Group::siteId))
                    .forEach(g ->
                            KpiRollup.value(kpi.aggregation(), g.totals())
                                    .ifPresent(v ->
                                            bars.add(
                                                    new Bar(
                                                            kpi.id(),
                                                            g.siteId(),
                                                            v,
                                                            Severity.of(
                                                                    v,
                                                                    thresholds.get(kpi.id()))))));
        }
        return bars;
    }

    private static List<KpiAlert> alerts(List<KpiDefinition> kpis, Alerts alerts) {
        Map<Long, String> codes = new HashMap<>();
        kpis.forEach(k -> codes.put(k.id(), k.code()));
        return alerts.items().stream()
                .map(a ->
                        new KpiAlert(
                                a.kpiId(),
                                codes.get(a.kpiId()),
                                a.siteId(),
                                a.month(),
                                a.value(),
                                a.severity()))
                .toList();
    }

    /** BR-13: active sites assigned to the template, among the chosen ones, without an upload. */
    private Missing missing(
            Template template, List<Long> siteIds, Period period, YearMonth currentMonth) {
        YearMonth month = MissingUploads.lastCompleteMonth(period, currentMonth);
        if (month == null) {
            return null;
        }
        Set<Long> expected = new LinkedHashSet<>(siteIds);
        expected.retainAll(template.siteIds());
        Set<Long> missing = new TreeSet<>(sites.activeAmong(expected));
        missing.removeAll(uploads.sitesWithActiveUpload(template.id(), month));
        return new Missing(month, List.copyOf(missing));
    }
}
