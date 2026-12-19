package dev.hossam.reporthub.datasets.application;

import java.util.Set;

/**
 * KPIs of a <em>locked</em> template changed in a way that changes their values (spec F3 D-2):
 * added, or a new aggregation, column or row limit. Published inside the template update's
 * transaction; F4's analytics listener recalculates the stored months of exactly these KPIs, so no
 * value stays stale (BR-04). Removed KPIs need no event: their values go with them (V5/V7 cascade).
 */
public record TemplateKpisChanged(long templateId, Set<Long> recalculateKpiIds) {

    public TemplateKpisChanged {
        recalculateKpiIds = Set.copyOf(recalculateKpiIds);
    }
}
