package dev.hossam.reporthub.analytics.domain;

import java.util.Optional;

/** {@code kpi_threshold} (owned by analytics, spec F7 D-3) and the severities it decides. */
public interface ThresholdRepository {

    /** How many stored months of a KPI are WARNING and CRITICAL. */
    record Counts(long warning, long critical) {}

    Optional<Threshold> find(long kpiId);

    /** Insert or replace the KPI's one threshold. */
    void save(long kpiId, Threshold threshold);

    /**
     * @return true if there was one to delete
     */
    boolean delete(long kpiId);

    /**
     * BR-12: judges every stored month of the KPI again in one set-based statement ({@code null} =
     * no threshold: all OK) and returns the new counts.
     */
    Counts remark(long kpiId, Threshold threshold);

    Counts counts(long kpiId);
}
