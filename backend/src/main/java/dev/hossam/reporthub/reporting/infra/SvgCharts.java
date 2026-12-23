package dev.hossam.reporthub.reporting.infra;

import dev.hossam.reporthub.reporting.domain.ReportRendering.ChartBar;
import dev.hossam.reporthub.reporting.domain.ReportRendering.ChartLimits;
import dev.hossam.reporthub.reporting.domain.ReportRendering.ChartPoint;
import dev.hossam.reporthub.reporting.domain.ReportRendering.ChartWriter;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.Paint;
import java.awt.geom.Rectangle2D;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.util.List;
import org.apache.batik.dom.GenericDOMImplementation;
import org.apache.batik.svggen.SVGGeneratorContext;
import org.apache.batik.svggen.SVGGraphics2D;
import org.jfree.chart.ChartFactory;
import org.jfree.chart.JFreeChart;
import org.jfree.chart.StandardChartTheme;
import org.jfree.chart.axis.CategoryLabelPositions;
import org.jfree.chart.plot.CategoryPlot;
import org.jfree.chart.plot.PlotOrientation;
import org.jfree.chart.plot.ValueMarker;
import org.jfree.chart.renderer.category.BarRenderer;
import org.jfree.chart.renderer.category.LineAndShapeRenderer;
import org.jfree.chart.renderer.category.StandardBarPainter;
import org.jfree.data.category.DefaultCategoryDataset;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;

/**
 * JFreeChart charts as SVG through Batik's {@code SVGGraphics2D} (Apache-2.0; JFreeSVG is GPL, see
 * ADR-005). Text is drawn as outlines with the bundled Noto Sans, so the SVG needs no font where
 * the PDF renders (no OS fonts in the container). Same picture rules as the dashboard (F5): one
 * series, time left to right (D-6), bars from zero coloured by severity, dashed limit lines.
 */
@Component
class SvgCharts implements ChartWriter {

    /** ~85 × 50 mm at 96 dpi: two charts side by side on A4 portrait. */
    private static final int WIDTH = 320;

    private static final int HEIGHT = 190;

    private static final Color SERIES = new Color(0x257de0);
    private static final Color WARNING = new Color(0xfbb315);
    private static final Color CRITICAL = new Color(0xdc3c3d);
    private static final Color GRID = new Color(0xe7e7e7);
    private static final Color AXIS = new Color(0x666666);
    private static final BasicStroke LIMIT =
            new BasicStroke(
                    1.2f,
                    BasicStroke.CAP_BUTT,
                    BasicStroke.JOIN_MITER,
                    10f,
                    new float[] {5f, 3f},
                    0f);

    private static final Font FONT = font("NotoSans-Regular.ttf");

    @Override
    public String trend(List<ChartPoint> points, String unit, ChartLimits limits) {
        DefaultCategoryDataset data = new DefaultCategoryDataset();
        points.forEach(p -> data.addValue(p.value(), "kpi", p.month()));
        JFreeChart chart =
                ChartFactory.createLineChart(
                        null, null, unit, data, PlotOrientation.VERTICAL, false, false, false);
        CategoryPlot plot = style(chart);
        LineAndShapeRenderer renderer = (LineAndShapeRenderer) plot.getRenderer();
        renderer.setSeriesPaint(0, SERIES);
        renderer.setSeriesStroke(0, new BasicStroke(2f));
        renderer.setDefaultShapesVisible(true);
        plot.getRangeAxis().setAutoRange(true);
        ((org.jfree.chart.axis.NumberAxis) plot.getRangeAxis()).setAutoRangeIncludesZero(false);
        if (points.size() > 8) {
            plot.getDomainAxis().setCategoryLabelPositions(CategoryLabelPositions.UP_45);
        }
        limits(plot, limits);
        return svg(chart);
    }

    @Override
    public String bySite(List<ChartBar> bars, String unit, ChartLimits limits) {
        DefaultCategoryDataset data = new DefaultCategoryDataset();
        bars.forEach(b -> data.addValue(b.value(), "kpi", b.label()));
        JFreeChart chart =
                ChartFactory.createBarChart(
                        null, null, unit, data, PlotOrientation.VERTICAL, false, false, false);
        CategoryPlot plot = style(chart);
        BarRenderer renderer =
                new BarRenderer() {
                    @Override
                    public Paint getItemPaint(int row, int column) {
                        return switch (bars.get(column).severity()) {
                            case "CRITICAL" -> CRITICAL;
                            case "WARNING" -> WARNING;
                            default -> SERIES;
                        };
                    }
                };
        renderer.setBarPainter(new StandardBarPainter()); // flat, no gradient or shadow
        renderer.setShadowVisible(false);
        renderer.setMaximumBarWidth(0.08);
        plot.setRenderer(renderer);
        if (bars.size() > 8) {
            plot.getDomainAxis().setCategoryLabelPositions(CategoryLabelPositions.UP_45);
        }
        limits(plot, limits);
        return svg(chart); // the bar range starts at zero (JFreeChart's default for bars)
    }

    private static CategoryPlot style(JFreeChart chart) {
        StandardChartTheme theme = new StandardChartTheme("report");
        theme.setExtraLargeFont(FONT.deriveFont(12f));
        theme.setLargeFont(FONT.deriveFont(10f));
        theme.setRegularFont(FONT.deriveFont(9f));
        theme.setSmallFont(FONT.deriveFont(8f));
        theme.apply(chart);
        chart.setBackgroundPaint(Color.WHITE);
        chart.setAntiAlias(true);
        CategoryPlot plot = chart.getCategoryPlot();
        plot.setBackgroundPaint(Color.WHITE);
        plot.setOutlineVisible(false);
        plot.setRangeGridlinePaint(GRID);
        plot.setRangeGridlineStroke(new BasicStroke(0.8f));
        plot.setDomainGridlinesVisible(false);
        plot.getDomainAxis().setTickLabelPaint(AXIS);
        plot.getRangeAxis().setTickLabelPaint(AXIS);
        plot.getRangeAxis().setLabelPaint(AXIS);
        // F5 D-6: categories run in dataset order, left to right, in both languages
        return plot;
    }

    private static void limits(CategoryPlot plot, ChartLimits limits) {
        if (limits == null) {
            return;
        }
        for (var value : List.of(limits.warning(), limits.critical())) {
            ValueMarker marker = new ValueMarker(value.doubleValue(), AXIS, LIMIT);
            plot.addRangeMarker(marker);
        }
    }

    private static String svg(JFreeChart chart) {
        Document doc =
                GenericDOMImplementation.getDOMImplementation()
                        .createDocument("http://www.w3.org/2000/svg", "svg", null);
        SVGGeneratorContext context = SVGGeneratorContext.createDefault(doc);
        context.setPrecision(3);
        SVGGraphics2D g = new SVGGraphics2D(context, true); // true = text as shapes
        g.setSVGCanvasSize(new Dimension(WIDTH, HEIGHT));
        chart.draw(g, new Rectangle2D.Double(0, 0, WIDTH, HEIGHT));
        StringWriter out = new StringWriter();
        try {
            g.stream(out, true);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            g.dispose();
        }
        return SvgSizeFixer.fix(out.toString());
    }

    private static Font font(String file) {
        try (InputStream in = SvgCharts.class.getResourceAsStream("/fonts/" + file)) {
            if (in == null) {
                throw new IllegalStateException("Bundled font missing: " + file);
            }
            return Font.createFont(Font.TRUETYPE_FONT, in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (FontFormatException e) {
            throw new IllegalStateException("Bundled font unreadable: " + file, e);
        }
    }
}
