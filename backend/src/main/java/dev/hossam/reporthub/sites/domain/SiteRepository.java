package dev.hossam.reporthub.sites.domain;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Storage for sites (a "port"); {@code infra.JdbcSiteRepository} implements it. */
public interface SiteRepository {

    /** All sites, sorted by code; {@code active} null = both active and inactive. */
    List<Site> findAll(Boolean active);

    /** The given sites that exist, sorted by code; {@code active} null = both. */
    List<Site> findByIds(Collection<Long> ids, Boolean active);

    /** Which of the given ids are existing, active sites. */
    Set<Long> activeIdsAmong(Collection<Long> ids);

    Optional<Site> findById(long id);

    /** True if another site (not {@code exceptId}; null = none) already has this code. */
    boolean codeTaken(SiteCode code, Long exceptId);

    /**
     * @throws org.springframework.dao.DataIntegrityViolationException if the code is taken
     */
    Site insert(SiteDraft draft);

    /**
     * @throws org.springframework.dao.DataIntegrityViolationException if the code is taken
     */
    Site update(long id, SiteDraft draft);
}
