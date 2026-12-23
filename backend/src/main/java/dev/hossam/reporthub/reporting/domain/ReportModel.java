package dev.hossam.reporthub.reporting.domain;

import java.util.List;
import java.util.Map;

/**
 * Everything one PDF shows, already in the report's language and number format, so the template
 * only places text (spec F6 D-1: the PDF does no maths of its own). Every string is user or
 * business data and is written with {@code th:text} only (escaped, threat model).
 *
 * @param text the labels of {@code reports/report_<lang>.properties}
 * @param logoDataUri null = no logo, the header shows the company name only
 * @param outliersNote "1,000 of 2,340 shown" when the table was cut (spec F6 D-4), else null
 * @param missing null = no complete month in the period
 */
public record ReportModel(
        String lang,
        Map<String, String> text,
        String companyName,
        String logoDataUri,
        String title,
        String from,
        String to,
        String sites,
        String generated,
        boolean noData,
        List<CardRow> cards,
        List<ChartRow> charts,
        List<OutlierRow> outliers,
        long outliersTotal,
        String outliersNote,
        Missing missing) {

    public ReportModel {
        text = Map.copyOf(text);
        cards = List.copyOf(cards);
        charts = List.copyOf(charts);
        outliers = List.copyOf(outliers);
    }

    public boolean rtl() {
        return "ar".equals(lang);
    }

    /**
     * One KPI of the summary table.
     *
     * @param value null = no data in the period
     * @param severity OK, WARNING or CRITICAL (for the CSS class)
     * @param severityText the word with a symbol, readable in black and white
     */
    public record CardRow(String name, String value, String severity, String severityText) {}

    /** One KPI's two charts as inline SVG (F6.1b); empty strings until then. */
    public record ChartRow(String name, String trendSvg, String bySiteSvg) {}

    /**
     * @param threshold the limit reached, number + unit only (kept LTR)
     * @param thresholdWords "or more" / "أو أكثر", written after it in the report's direction
     */
    public record OutlierRow(
            String site,
            String month,
            String kpi,
            String value,
            String threshold,
            String thresholdWords,
            String severity,
            String severityText) {}

    public record Missing(String month, List<String> sites) {
        public Missing {
            sites = List.copyOf(sites);
        }
    }
}
