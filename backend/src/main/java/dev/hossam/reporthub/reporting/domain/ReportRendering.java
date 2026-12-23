package dev.hossam.reporthub.reporting.domain;

import java.math.BigDecimal;
import java.util.List;

/** Ports to the template engine and the PDF renderer ({@code reporting.infra}). */
public final class ReportRendering {

    private ReportRendering() {}

    /** {@code ReportModel} → XHTML (Thymeleaf, escaped text only). */
    public interface HtmlWriter {
        String write(ReportModel model);
    }

    /** XHTML → PDF with the bundled fonts; loads nothing from outside. */
    public interface PdfWriter {
        Pdf write(String xhtml);
    }

    /**
     * Charts as inline SVG (F6.1b). Only Latin text goes inside (months, site codes, numbers,
     * units); names and legends stay in the HTML, where Arabic is shaped.
     */
    public interface ChartWriter {
        String trend(List<ChartPoint> points, String unit, ChartLimits limits);

        String bySite(List<ChartBar> bars, String unit, ChartLimits limits);
    }

    /** One month; {@code value} null = no data that month (a gap, not a zero). */
    public record ChartPoint(String month, BigDecimal value) {}

    /** One site's bar; {@code severity} OK, WARNING or CRITICAL picks its colour. */
    public record ChartBar(String label, BigDecimal value, String severity) {}

    /** The KPI's limits, drawn as dashed lines; null when the KPI has none. */
    public record ChartLimits(BigDecimal warning, BigDecimal critical) {}

    /** A rendered report. */
    public record Pdf(byte[] bytes, int pages) {}
}
