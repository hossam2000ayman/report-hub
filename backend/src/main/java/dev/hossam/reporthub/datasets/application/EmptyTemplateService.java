package dev.hossam.reporthub.datasets.application;

import dev.hossam.reporthub.datasets.domain.EmptyTemplateFile;
import dev.hossam.reporthub.datasets.domain.HeaderLanguage;
import dev.hossam.reporthub.datasets.domain.Template;
import java.util.Locale;
import org.springframework.stereotype.Service;

/**
 * The empty Excel file an uploader fills in (US-05), so their file always has the right headers.
 */
@Service
public class EmptyTemplateService {

    private final TemplateQueries templates;
    private final EmptyTemplateFile writer;

    public EmptyTemplateService(TemplateQueries templates, EmptyTemplateFile writer) {
        this.templates = templates;
        this.writer = writer;
    }

    /** The file and a download name that is safe in any browser and file system. */
    public record TemplateFile(String fileName, byte[] bytes) {}

    public TemplateFile download(long templateId, HeaderLanguage language) {
        Template template = templates.find(templateId); // 404 if missing
        String suffix = language == HeaderLanguage.AR ? "-ar" : "";
        return new TemplateFile(
                "template-" + templateId + "-" + slug(template.nameEn()) + suffix + ".xlsx",
                writer.write(template, language));
    }

    /** "Climate / Warehouses" → "climate-warehouses": ASCII letters and digits only. */
    static String slug(String name) {
        String slug =
                name.toLowerCase(Locale.ROOT)
                        .replaceAll("[^a-z0-9]+", "-")
                        .replaceAll("(^-+|-+$)", "");
        if (slug.length() > 40) {
            slug = slug.substring(0, 40).replaceAll("-+$", "");
        }
        return slug.isEmpty() ? "template" : slug;
    }
}
