package dev.hossam.reporthub.reporting.infra;

import com.openhtmltopdf.bidi.support.ICUBidiReorderer;
import com.openhtmltopdf.bidi.support.ICUBidiSplitter;
import com.openhtmltopdf.extend.FSSupplier;
import com.openhtmltopdf.outputdevice.helper.BaseRendererBuilder.FontStyle;
import com.openhtmltopdf.outputdevice.helper.ExternalResourceControlPriority;
import com.openhtmltopdf.pdfboxout.PdfBoxRenderer;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import com.openhtmltopdf.svgsupport.BatikSVGDrawer;
import dev.hossam.reporthub.reporting.domain.ReportRendering.Pdf;
import dev.hossam.reporthub.reporting.domain.ReportRendering.PdfWriter;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * XHTML → PDF with OpenHTMLtoPDF (ADR-005). The three spike rules: bundled fonts registered by
 * stream (never OS fonts), ICU bidi for Arabic, and (F6.1b) integer-sized SVG. Nothing outside the
 * document is ever loaded: only the inline logo ({@code data:image/png|jpeg}) passes the resource
 * gate, so report content can't make the server fetch a URL or read a file (threat model, SSRF).
 */
@Component
class OpenHtmlPdfWriter implements PdfWriter {

    private static final Pattern INLINE_IMAGE =
            Pattern.compile("^data:image/(png|jpeg);base64,[A-Za-z0-9+/=]+$");

    private record Font(String file, String family, int weight) {}

    private static final Font[] FONTS = {
        new Font("NotoSans-Regular.ttf", "Noto Sans", 400),
        new Font("NotoSans-Bold.ttf", "Noto Sans", 700),
        new Font("NotoNaskhArabic-Regular.ttf", "Noto Naskh Arabic", 400),
        new Font("NotoNaskhArabic-Bold.ttf", "Noto Naskh Arabic", 700),
    };

    @Override
    public Pdf write(String xhtml) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(256 * 1024);
        PdfRendererBuilder builder = new PdfRendererBuilder();
        for (Font font : FONTS) {
            builder.useFont(
                    stream(font.file()), font.family(), font.weight(), FontStyle.NORMAL, true);
        }
        builder.useUnicodeBidiSplitter(new ICUBidiSplitter.ICUBidiSplitterFactory());
        builder.useUnicodeBidiReorderer(new ICUBidiReorderer());
        builder.useSVGDrawer(new BatikSVGDrawer());
        builder.useExternalResourceAccessControl(
                (uri, type) -> uri != null && INLINE_IMAGE.matcher(uri).matches(),
                ExternalResourceControlPriority.RUN_BEFORE_RESOLVING_URI);
        builder.useExternalResourceAccessControl(
                (uri, type) -> uri != null && uri.startsWith("data:"),
                ExternalResourceControlPriority.RUN_AFTER_RESOLVING_URI);
        builder.withHtmlContent(xhtml, null);
        builder.toStream(out);
        try (PdfBoxRenderer renderer = builder.buildPdfRenderer()) {
            // createPDF() closes the document; this keeps it open long enough to count its pages
            renderer.createPDFWithoutClosing();
            int pages = renderer.getPdfDocument().getNumberOfPages();
            renderer.getPdfDocument().save(out);
            return new Pdf(out.toByteArray(), pages);
        } catch (IOException e) {
            throw new UncheckedIOException("Rendering the report failed", e);
        }
    }

    private static FSSupplier<InputStream> stream(String file) {
        return () -> {
            InputStream in = OpenHtmlPdfWriter.class.getResourceAsStream("/fonts/" + file);
            if (in == null) {
                throw new IllegalStateException("Bundled font missing: " + file);
            }
            return in;
        };
    }
}
