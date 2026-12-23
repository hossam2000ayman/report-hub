package dev.hossam.reporthub.reporting.infra;

import static org.assertj.core.api.Assertions.assertThat;

import dev.hossam.reporthub.reporting.domain.ReportRendering.ChartBar;
import dev.hossam.reporthub.reporting.domain.ReportRendering.ChartLimits;
import dev.hossam.reporthub.reporting.domain.ReportRendering.ChartPoint;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

/** ADR-005 spike rule 2 and spec F6 §3 charts, without Spring or a database. */
class SvgChartsTest {

    private final SvgCharts charts = new SvgCharts();

    @Test
    void NFR03_svgSizeFixerWritesIntegersAndViewBox() {
        String fixed =
                SvgSizeFixer.fix(
                        "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"480.0\" height='260.5'>"
                                + "<g/></svg>");

        assertThat(fixed)
                .startsWith("<svg")
                .contains("width=\"480\"")
                .contains("height=\"261\"")
                .contains("viewBox=\"0 0 480 261\"");
        // the prolog and doctype a generator writes are dropped: the SVG is embedded inline
        assertThat(
                        SvgSizeFixer.fix(
                                "<?xml version=\"1.0\"?>\n<!DOCTYPE svg PUBLIC \"x\" \"y\">\n"
                                        + "<svg width=\"10\" height=\"20\" viewBox=\"0 0 10 20\"></svg>"))
                .isEqualTo("<svg width=\"10\" height=\"20\" viewBox=\"0 0 10 20\"></svg>");
    }

    @Test
    void US12_trendChartIsInlineSvgWithTextAsShapes() {
        String svg =
                charts.trend(
                        List.of(
                                new ChartPoint("2026-08", new BigDecimal("27.5")),
                                new ChartPoint("2026-09", null),
                                new ChartPoint("2026-10", new BigDecimal("22.5"))),
                        "°C",
                        new ChartLimits(new BigDecimal("25"), new BigDecimal("30")));

        assertThat(svg).startsWith("<svg").contains("viewBox=\"0 0 ");
        assertThat(svg).doesNotContain("<?xml").doesNotContain("<!DOCTYPE");
        // text is drawn as outlines with the bundled font: no font needed where the PDF renders
        assertThat(svg).doesNotContain("<text").contains("<path");
    }

    @Test
    void US12_bySiteChartColoursSeverity() {
        String svg =
                charts.bySite(
                        List.of(
                                new ChartBar("WH-01", new BigDecimal("21"), "OK"),
                                new ChartBar("WH-02", new BigDecimal("31.25"), "CRITICAL")),
                        "°C",
                        null);

        assertThat(svg).startsWith("<svg").doesNotContain("<text");
        // the critical bar in the status palette (#dc3c3d; Batik writes it as rgb)
        assertThat(svg).contains("fill:rgb(220,60,61)");
        assertThat(svg).contains("fill:rgb(37,125,224)"); // the OK bar, series blue
    }
}
