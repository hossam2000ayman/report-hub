package dev.hossam.reporthub.reporting.infra;

import dev.hossam.reporthub.reporting.domain.ReportModel;
import dev.hossam.reporthub.reporting.domain.ReportRendering.HtmlWriter;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.springframework.stereotype.Component;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

/**
 * Spec F6 D-3: Thymeleaf's engine on its own (no Spring MVC view resolution, so the SPA fallback of
 * T0.3 is untouched). XML mode because the PDF renderer needs well-formed XHTML. Templates come
 * from the classpath only ({@code reports/}); user data enters as variables, escaped by {@code
 * th:text}.
 */
@Component
class ThymeleafReportHtml implements HtmlWriter {

    private final TemplateEngine engine;

    ThymeleafReportHtml() {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("");
        resolver.setSuffix(".html");
        resolver.setTemplateMode(TemplateMode.XML);
        resolver.setCharacterEncoding(StandardCharsets.UTF_8.name());
        resolver.setCacheable(true);
        resolver.setCheckExistence(true);
        engine = new TemplateEngine();
        engine.setTemplateResolver(resolver);
    }

    @Override
    public String write(ReportModel model) {
        Context context = new Context(Locale.forLanguageTag(model.lang()));
        context.setVariable("r", model);
        // the Unicode isolate marks of the ltr fragment, by name so the template has no invisible
        // text
        context.setVariable("lri", "\u2066");
        context.setVariable("pdi", "\u2069");
        return engine.process("reports/report", context);
    }
}
