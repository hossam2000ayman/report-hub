package dev.hossam.reporthub.sites.application;

import dev.hossam.reporthub.shared.error.ApiException;
import dev.hossam.reporthub.shared.error.ErrorCode;
import dev.hossam.reporthub.shared.security.Roles;
import dev.hossam.reporthub.shared.security.SignedInUser;
import dev.hossam.reporthub.sites.domain.Site;
import dev.hossam.reporthub.sites.domain.SiteRepository;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read side of sites, used by the sites API and by other modules (e.g. identity checks the site ids
 * of a user). BR-05: the filter by the user's sites happens in the query, never only in the UI.
 */
@Service
@Transactional(readOnly = true)
public class SiteQueries {

    private final SiteRepository sites;

    public SiteQueries(SiteRepository sites) {
        this.sites = sites;
    }

    /** ADMIN: every site; others: only their assigned sites (BR-05). Sorted by code. */
    public List<Site> listVisible(SignedInUser user, Boolean active) {
        if (Roles.ADMIN.equals(user.roleName())) {
            return sites.findAll(active);
        }
        return sites.findByIds(user.siteIds(), active);
    }

    /**
     * BR-08: deactivated sites keep their history but take no uploads. F4's upload use case calls
     * this before reading a file.
     *
     * @throws ApiException 404 {@code NOT_FOUND} if the site doesn't exist, 409 {@code
     *     SITE_INACTIVE} if it is deactivated
     */
    public Site requireActive(long siteId) {
        Site site =
                sites.findById(siteId)
                        .orElseThrow(
                                () -> new ApiException(ErrorCode.NOT_FOUND, "Site not found."));
        if (!site.active()) {
            throw new ApiException(
                    ErrorCode.SITE_INACTIVE, "This site is deactivated and can't receive uploads.");
        }
        return site;
    }

    /**
     * BR-05 for other modules (dashboard F5, report F6): the ids of every site the user may see.
     * ADMIN: all sites, active or not (deactivated sites keep their history, BR-08); others: their
     * assigned sites.
     */
    public Set<Long> visibleIds(SignedInUser user) {
        if (Roles.ADMIN.equals(user.roleName())) {
            Set<Long> all = new LinkedHashSet<>();
            sites.findAll(null).forEach(s -> all.add(s.id()));
            return all;
        }
        return Set.copyOf(user.siteIds());
    }

    /** The given sites that exist, active or not, sorted by code (names for the PDF, F6). */
    public List<Site> byIds(Collection<Long> ids) {
        return ids.isEmpty() ? List.of() : sites.findByIds(ids, null);
    }

    /** Which of the given ids are existing, active sites (BR-13: only those can be "missing"). */
    public Set<Long> activeAmong(Collection<Long> ids) {
        return ids.isEmpty() ? Set.of() : sites.activeIdsAmong(ids);
    }

    /**
     * The ids that are not existing, active sites, in the order given (empty = all fine). Used to
     * refuse assigning a user to a missing or deactivated site.
     */
    public Set<Long> unknownOrInactive(Collection<Long> ids) {
        Set<Long> wanted = new LinkedHashSet<>(ids);
        wanted.removeAll(sites.activeIdsAmong(wanted));
        return wanted;
    }
}
