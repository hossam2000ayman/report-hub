package dev.hossam.reporthub.datasets.domain;

import java.util.List;
import java.util.Optional;

/** Storage for templates (a "port"); {@code infra.JdbcTemplateRepository} implements it. */
public interface TemplateRepository {

    /** All templates, sorted by English name, with their site ids and counts. */
    List<TemplateSummary> findAllSummaries();

    Optional<Template> findById(long id);

    /**
     * Locks the template row ({@code select ... for update}) until the transaction ends, then reads
     * it. Template updates and the first upload both take this lock, so they never interleave (spec
     * F3 D-6).
     */
    Optional<Template> lockById(long id);

    /** True if another template ({@code exceptId} null = none) has either name, any case. */
    boolean nameTaken(String nameEn, String nameAr, Long exceptId);

    /**
     * @throws org.springframework.dao.DataIntegrityViolationException on a name race
     */
    Template insert(TemplateDefinition definition);

    /**
     * Saves the whole aggregate in the caller's transaction: names, columns (update by id, insert
     * new, delete missing), KPIs (likewise) and sites.
     */
    Template update(long id, TemplateDefinition definition);

    void markLocked(long id);

    boolean isAssigned(long templateId, long siteId);

    /** The template a KPI belongs to; empty if the KPI doesn't exist. */
    Optional<Long> templateOfKpi(long kpiId);
}
