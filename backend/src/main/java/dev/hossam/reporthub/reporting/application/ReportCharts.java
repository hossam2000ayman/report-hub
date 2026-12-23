package dev.hossam.reporthub.reporting.application;

import dev.hossam.reporthub.analytics.application.Dashboard;
import dev.hossam.reporthub.analytics.domain.Threshold;
import dev.hossam.reporthub.reporting.domain.ReportModel.ChartRow;
import dev.hossam.reporthub.reporting.domain.ReportNumbers;
import dev.hossam.reporthub.reporting.domain.ReportRendering.ChartBar;
import dev.hossam.reporthub.reporting.domain.ReportRendering.ChartLimits;
import dev.hossam.reporthub.reporting.domain.ReportRendering.ChartPoint;
import dev.hossam.reporthub.reporting.domain.ReportRendering.ChartWriter;
import dev.hossam.reporthub.sites.domain.Site;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Spec F6 §3: per KPI, a trend by month and a site comparison, from the same {@link Dashboard} as
 * the summary (D-1: no maths of its own). KPIs without any data get no charts.
 */
@Component
public class ReportCharts {

    private final ChartWriter writer;

    public ReportCharts(ChartWriter writer) {
        this.writer = writer;
    }

    public List<ChartRow> charts(Dashboard dashboard, String lang, Map<Long, Site> sites) {
        boolean ar = "ar".equals(lang);
        List<ChartRow> rows = new ArrayList<>();
        for (Dashboard.Card card : dashboard.kpis()) {
            if (card.value() == null) {
                continue;
            }
            long kpiId = card.kpi().id();
            Map<YearMonth, BigDecimal> byMonth = new HashMap<>();
            dashboard.trend().stream()
                    .filter(p -> p.kpiId() == kpiId)
                    .forEach(p -> byMonth.put(p.month(), p.value()));
            List<ChartPoint> points = new ArrayList<>();
            for (YearMonth m = dashboard.period().from();
                    !m.isAfter(dashboard.period().to());
                    m = m.plusMonths(1)) {
                points.add(new ChartPoint(m.toString(), byMonth.get(m))); // a gap, not a zero
            }
            List<ChartBar> bars =
                    dashboard.bySite().stream()
                            .filter(b -> b.kpiId() == kpiId)
                            .map(b ->
                                    new ChartBar(
                                            sites.containsKey(b.siteId())
                                                    ? sites.get(b.siteId()).code()
                                                    : "#" + b.siteId(),
                                            b.value(),
                                            b.severity().name()))
                            .toList();
            Threshold t = card.threshold();
            ChartLimits limits = t == null ? null : new ChartLimits(t.warning(), t.critical());
            String unit = card.kpi().unit();
            // numbers stay out of the sentence: the template keeps each one LTR (spike rule 1)
            String warning = t == null ? null : ReportNumbers.withUnit(t.warning(), unit);
            String critical = t == null ? null : ReportNumbers.withUnit(t.critical(), unit);
            rows.add(
                    new ChartRow(
                            ar ? card.kpi().nameAr() : card.kpi().nameEn(),
                            writer.trend(points, unit, limits),
                            writer.bySite(bars, unit, limits),
                            warning,
                            critical));
        }
        return rows;
    }
}
