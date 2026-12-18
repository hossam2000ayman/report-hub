package dev.hossam.reporthub.sites.api;

import dev.hossam.reporthub.shared.security.Roles;
import dev.hossam.reporthub.shared.security.SignedInUser;
import dev.hossam.reporthub.sites.application.SiteQueries;
import dev.hossam.reporthub.sites.domain.Site;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Sites visible to the signed-in user (contract {@code listSites}). Create/update: F2.1. */
@RestController
@RequestMapping("/api/sites")
class SiteController {

    private final SiteQueries siteQueries;

    SiteController(SiteQueries siteQueries) {
        this.siteQueries = siteQueries;
    }

    /** {@code active} omitted = active and inactive (history views); pickers send true (F2 D-3). */
    @GetMapping
    @PreAuthorize(Roles.ANY_SIGNED_IN)
    List<SiteResponse> list(
            @AuthenticationPrincipal SignedInUser user,
            @RequestParam(required = false) Boolean active) {
        return siteQueries.listVisible(user, active).stream().map(SiteResponse::from).toList();
    }

    /** The contract's {@code Site}. */
    record SiteResponse(
            long id, String code, String nameEn, String nameAr, String city, boolean active) {

        static SiteResponse from(Site site) {
            return new SiteResponse(
                    site.id(),
                    site.code(),
                    site.nameEn(),
                    site.nameAr(),
                    site.city(),
                    site.active());
        }
    }
}
