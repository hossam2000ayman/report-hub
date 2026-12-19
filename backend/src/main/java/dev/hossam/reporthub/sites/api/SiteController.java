package dev.hossam.reporthub.sites.api;

import dev.hossam.reporthub.shared.security.Roles;
import dev.hossam.reporthub.shared.security.SignedInUser;
import dev.hossam.reporthub.sites.application.SiteAdminService;
import dev.hossam.reporthub.sites.application.SiteAdminService.SiteInput;
import dev.hossam.reporthub.sites.application.SiteQueries;
import dev.hossam.reporthub.sites.domain.Site;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Sites (contract tag {@code sites}): everyone reads their visible sites; admins create and edit.
 */
@RestController
@RequestMapping("/api/sites")
class SiteController {

    private final SiteQueries siteQueries;
    private final SiteAdminService siteAdmin;

    SiteController(SiteQueries siteQueries, SiteAdminService siteAdmin) {
        this.siteQueries = siteQueries;
        this.siteAdmin = siteAdmin;
    }

    /** {@code active} omitted = active and inactive (history views); pickers send true (F2 D-3). */
    @GetMapping
    @PreAuthorize(Roles.ANY_SIGNED_IN)
    List<SiteResponse> list(
            @AuthenticationPrincipal SignedInUser user,
            @RequestParam(required = false) Boolean active) {
        return siteQueries.listVisible(user, active).stream().map(SiteResponse::from).toList();
    }

    @PostMapping
    @PreAuthorize(Roles.ADMIN_ONLY)
    ResponseEntity<SiteResponse> create(
            @AuthenticationPrincipal SignedInUser admin, @Valid @RequestBody SiteRequest body) {
        Site created = siteAdmin.create(admin.id(), body.toInput());
        return ResponseEntity.created(URI.create("/api/sites/" + created.id()))
                .body(SiteResponse.from(created));
    }

    /** Also how a site is deactivated or reactivated ({@code active}, BR-08); never deleted. */
    @PutMapping("/{siteId}")
    @PreAuthorize(Roles.ADMIN_ONLY)
    SiteResponse update(
            @AuthenticationPrincipal SignedInUser admin,
            @PathVariable long siteId,
            @Valid @RequestBody SiteRequest body) {
        return SiteResponse.from(siteAdmin.update(admin.id(), siteId, body.toInput()));
    }

    /**
     * Contract {@code SiteInput}. Only presence and rough sizes here; the real rules (normalised
     * code, trimmed names) live in {@code SiteDraft}, so every problem is reported together.
     */
    record SiteRequest(
            @NotNull @Size(max = 40) String code,
            @NotNull @Size(max = 200) String nameEn,
            @NotNull @Size(max = 200) String nameAr,
            @Size(max = 200) String city,
            @NotNull Boolean active) {

        SiteInput toInput() {
            return new SiteInput(code, nameEn, nameAr, city, active);
        }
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
