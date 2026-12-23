package dev.hossam.reporthub.datasets.domain;

import java.util.List;
import java.util.Set;
import org.springframework.modulith.NamedInterface;

/**
 * A saved template with its columns (in order), KPIs and assigned sites.
 *
 * @param locked true once it has uploads (BR-11): columns can't change any more
 */
@NamedInterface("model")
public record Template(
        long id,
        String nameEn,
        String nameAr,
        boolean locked,
        List<TemplateColumn> columns,
        List<KpiDefinition> kpis,
        Set<Long> siteIds) {

    public Template {
        columns = List.copyOf(columns);
        kpis = List.copyOf(kpis);
        siteIds = Set.copyOf(siteIds);
    }

    /** A copy whose site list shows only the given sites (BR-05 for non-admins, spec F3 D-5). */
    public Template withVisibleSites(Set<Long> visible) {
        return new Template(
                id,
                nameEn,
                nameAr,
                locked,
                columns,
                kpis,
                siteIds.stream()
                        .filter(visible::contains)
                        .collect(java.util.stream.Collectors.toSet()));
    }
}
