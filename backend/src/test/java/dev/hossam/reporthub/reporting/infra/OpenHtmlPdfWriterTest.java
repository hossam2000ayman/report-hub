package dev.hossam.reporthub.reporting.infra;

import static org.assertj.core.api.Assertions.assertThat;

import dev.hossam.reporthub.reporting.domain.ReportRendering.Pdf;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

/**
 * ADR-005 spike rule 1 checked on real PDF output: text is extracted in visual order (by position,
 * left to right), so a flipped "°C 38" would show up here.
 */
class OpenHtmlPdfWriterTest {

    private final OpenHtmlPdfWriter writer = new OpenHtmlPdfWriter();

    private static String page(String body) {
        return """
        <html xmlns="http://www.w3.org/1999/xhtml" lang="ar" dir="rtl"><head><style>
        body { font-family: 'Noto Naskh Arabic', 'Noto Sans'; }
        .ltr { direction: ltr; unicode-bidi: bidi-override; white-space: nowrap; }
        </style></head><body>%s</body></html>
        """
                .formatted(body);
    }

    private static String visualText(Pdf pdf) throws Exception {
        try (PDDocument doc = Loader.loadPDF(pdf.bytes())) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            return stripper.getText(doc);
        }
    }

    @Test
    void NFR03_numberAndUnitKeepTheirOrderInsideAnArabicSentence() throws Exception {
        Pdf pdf =
                writer.write(
                        page(
                                "<p>تحذير <span dir=\"ltr\" class=\"ltr\">\u206638 °C\u2069</span>، حرج"
                                        + " <span dir=\"ltr\" class=\"ltr\">\u206642 °C\u2069</span></p>"
                                        + "<p><span dir=\"ltr\" class=\"ltr\">2025-12 – 2026-11</span></p>"));

        String text = visualText(pdf);

        assertThat(pdf.pages()).isEqualTo(1);
        String plain = text.replace("\u2066", "").replace("\u2069", "");
        assertThat(plain).contains("38 °C").contains("42 °C").doesNotContain("°C 38");
        assertThat(text).doesNotContain("#"); // the isolate marks draw nothing
        assertThat(text).contains("2025-12 – 2026-11");
    }

    @Test
    void SSRF_onlyInlineImagesAreLoaded() throws Exception {
        // a remote image (or a local file) is skipped, never fetched; the page still renders
        Pdf pdf =
                writer.write(
                        page(
                                "<p>x</p><img src=\"http://127.0.0.1:9/never.png\"/>"
                                        + "<img src=\"file:///etc/passwd\"/>"));

        assertThat(pdf.pages()).isEqualTo(1);
        assertThat(visualText(pdf)).contains("x");
    }
}
