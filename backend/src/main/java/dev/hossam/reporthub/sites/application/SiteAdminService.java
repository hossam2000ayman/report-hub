package dev.hossam.reporthub.sites.application;

import dev.hossam.reporthub.audit.application.AuditService;
import dev.hossam.reporthub.shared.error.ApiException;
import dev.hossam.reporthub.shared.error.ErrorCode;
import dev.hossam.reporthub.sites.domain.InvalidSiteException;
import dev.hossam.reporthub.sites.domain.Site;
import dev.hossam.reporthub.sites.domain.SiteDraft;
import dev.hossam.reporthub.sites.domain.SiteRepository;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Admin creates and edits sites (US-03), including deactivating and reactivating them (BR-08). Each
 * change is one transaction with its audit entry (spec F2 D-6); sites are never deleted.
 */
@Service
public class SiteAdminService {

    private final SiteRepository sites;
    private final AuditService audit;

    public SiteAdminService(SiteRepository sites, AuditService audit) {
        this.sites = sites;
        this.audit = audit;
    }

    /** What an admin sends (contract {@code SiteInput}). */
    public record SiteInput(
            String code, String nameEn, String nameAr, String city, boolean active) {}

    @Transactional
    public Site create(long actorId, SiteInput input) {
        SiteDraft draft = validate(input);
        if (sites.codeTaken(draft.code(), null)) {
            throw duplicateCode();
        }
        Site created;
        try {
            created = sites.insert(draft);
        } catch (DataIntegrityViolationException e) {
            throw duplicateCode(); // another admin took the code at the same moment
        }
        audit.record(actorId, "SITE_CREATED", "SITE", created.id(), describe(created));
        return created;
    }

    @Transactional
    public Site update(long actorId, long siteId, SiteInput input) {
        Site current =
                sites.findById(siteId)
                        .orElseThrow(
                                () -> new ApiException(ErrorCode.NOT_FOUND, "Site not found."));
        SiteDraft draft = validate(input);
        if (sites.codeTaken(draft.code(), siteId)) {
            throw duplicateCode();
        }
        Map<String, Map<String, Object>> changes = changes(current, draft);
        if (changes.isEmpty()) {
            return current; // nothing to save, nothing to audit
        }
        Site updated;
        try {
            updated = sites.update(siteId, draft);
        } catch (DataIntegrityViolationException e) {
            throw duplicateCode();
        }
        audit.record(actorId, "SITE_UPDATED", "SITE", siteId, changes);
        return updated;
    }

    private static SiteDraft validate(SiteInput input) {
        try {
            return SiteDraft.parse(
                    input.code(), input.nameEn(), input.nameAr(), input.city(), input.active());
        } catch (InvalidSiteException e) {
            throw new ApiException(
                    ErrorCode.VALIDATION_FAILED, "Some fields are invalid.", e.problems());
        }
    }

    /** Old → new for every changed field (BR-09 style, like user changes). */
    private static Map<String, Map<String, Object>> changes(Site current, SiteDraft draft) {
        Map<String, Map<String, Object>> changes = new LinkedHashMap<>();
        compare(changes, "code", current.code(), draft.code().value());
        compare(changes, "nameEn", current.nameEn(), draft.nameEn());
        compare(changes, "nameAr", current.nameAr(), draft.nameAr());
        compare(changes, "city", current.city(), draft.city());
        compare(changes, "active", current.active(), draft.active());
        return changes;
    }

    private static void compare(
            Map<String, Map<String, Object>> changes, String field, Object old, Object now) {
        if (!Objects.equals(old, now)) {
            Map<String, Object> change = new HashMap<>(); // allows null (e.g. city removed)
            change.put("old", old);
            change.put("new", now);
            changes.put(field, change);
        }
    }

    private static Map<String, Object> describe(Site site) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("code", site.code());
        details.put("nameEn", site.nameEn());
        details.put("nameAr", site.nameAr());
        details.put("city", site.city());
        details.put("active", site.active());
        return details;
    }

    private static ApiException duplicateCode() {
        return new ApiException(ErrorCode.DUPLICATE, "Another site already uses this code.");
    }
}
