package dev.hossam.reporthub.analytics.domain;

import java.time.YearMonth;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/** Storage of KPI values and the thresholds they are judged by. */
public interface KpiValueRepository {

    /** BR-04: removes these KPIs' values for one site and month (the replaced upload's values). */
    void delete(long siteId, YearMonth month, Collection<Long> kpiIds);

    void insert(List<KpiValue> values);

    /** Thresholds of these KPIs; KPIs without one are absent (everything is OK until F7). */
    Map<Long, Threshold> thresholds(Collection<Long> kpiIds);
}
