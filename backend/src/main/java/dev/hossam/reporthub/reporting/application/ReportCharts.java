package dev.hossam.reporthub.reporting.application;

import dev.hossam.reporthub.analytics.application.Dashboard;
import dev.hossam.reporthub.reporting.domain.ReportModel.ChartRow;
import dev.hossam.reporthub.sites.domain.Site;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Per KPI, a trend and a site comparison chart as inline SVG. Added in F6.1b; none until then. */
@Component
public class ReportCharts {

    public List<ChartRow> charts(Dashboard dashboard, String lang, Map<Long, Site> sites) {
        return List.of();
    }
}
