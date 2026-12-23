package dev.hossam.reporthub.reporting.domain;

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

    /** A rendered report. */
    public record Pdf(byte[] bytes, int pages) {}
}
