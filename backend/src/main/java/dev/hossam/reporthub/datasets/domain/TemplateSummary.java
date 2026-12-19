package dev.hossam.reporthub.datasets.domain;

import java.util.Set;

/** One line of the templates list: counts instead of the full column and KPI lists. */
public record TemplateSummary(
        long id,
        String nameEn,
        String nameAr,
        boolean locked,
        Set<Long> siteIds,
        int columnCount,
        int kpiCount) {

    public TemplateSummary {
        siteIds = Set.copyOf(siteIds);
    }

    public TemplateSummary withVisibleSites(Set<Long> visible) {
        return new TemplateSummary(
                id,
                nameEn,
                nameAr,
                locked,
                siteIds.stream()
                        .filter(visible::contains)
                        .collect(java.util.stream.Collectors.toSet()),
                columnCount,
                kpiCount);
    }
}
