package dev.hossam.reporthub.datasets.application;

import dev.hossam.reporthub.datasets.domain.Template;
import dev.hossam.reporthub.datasets.domain.TemplateRepository;
import dev.hossam.reporthub.datasets.domain.TemplateSummary;
import dev.hossam.reporthub.shared.error.ApiException;
import dev.hossam.reporthub.shared.error.ErrorCode;
import dev.hossam.reporthub.shared.security.Roles;
import dev.hossam.reporthub.shared.security.SignedInUser;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read side of templates. Every signed-in user sees every template (they hold no site data), but a
 * non-admin sees only their own sites in a template's site list (BR-05, spec F3 D-5).
 */
@Service
@Transactional(readOnly = true)
public class TemplateQueries {

    private final TemplateRepository templates;

    public TemplateQueries(TemplateRepository templates) {
        this.templates = templates;
    }

    public List<TemplateSummary> list(SignedInUser user) {
        List<TemplateSummary> all = templates.findAllSummaries();
        if (isAdmin(user)) {
            return all;
        }
        return all.stream().map(t -> t.withVisibleSites(user.siteIds())).toList();
    }

    /**
     * @throws ApiException 404 if missing
     */
    public Template get(SignedInUser user, long templateId) {
        Template template = find(templateId);
        return isAdmin(user) ? template : template.withVisibleSites(user.siteIds());
    }

    /** The full definition, for other modules (the upload validates against it, F4). */
    public Template find(long templateId) {
        return templates
                .findById(templateId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Template not found."));
    }

    /**
     * The template a KPI belongs to (spec F7: thresholds take that template's row lock).
     *
     * @throws ApiException 404 if the KPI doesn't exist
     */
    public long templateOfKpi(long kpiId) {
        return templates
                .templateOfKpi(kpiId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "KPI not found."));
    }

    /** Spec F3 D-4: only sites assigned to a template may upload it (F4). */
    public boolean isAssigned(long templateId, long siteId) {
        return templates.isAssigned(templateId, siteId);
    }

    private static boolean isAdmin(SignedInUser user) {
        return Roles.ADMIN.equals(user.roleName());
    }
}
