package dev.hossam.reporthub.datasets.application;

import dev.hossam.reporthub.datasets.domain.Template;
import dev.hossam.reporthub.datasets.domain.TemplateRepository;
import dev.hossam.reporthub.shared.error.ApiException;
import dev.hossam.reporthub.shared.error.ErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The template row lock (spec F3 D-6). F4 calls {@link #lockForUpload} inside the upload
 * transaction; template updates take the same lock, so a column change and a first upload never
 * interleave. Both need the caller's transaction (the lock lasts until it ends).
 */
@Service
public class TemplateLocks {

    private final TemplateRepository templates;

    public TemplateLocks(TemplateRepository templates) {
        this.templates = templates;
    }

    /**
     * Locks the template and marks it locked (BR-11), returning the definition the upload must be
     * validated against.
     *
     * @throws ApiException 404 if the template doesn't exist
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Template lockForUpload(long templateId) {
        Template template =
                templates
                        .lockById(templateId)
                        .orElseThrow(
                                () -> new ApiException(ErrorCode.NOT_FOUND, "Template not found."));
        if (!template.locked()) {
            templates.markLocked(templateId);
        }
        return template;
    }

    /** Locks the template row for a change of its KPIs or thresholds (F7). */
    @Transactional(propagation = Propagation.MANDATORY)
    public Template lockForChange(long templateId) {
        return templates
                .lockById(templateId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Template not found."));
    }
}
