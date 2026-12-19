package dev.hossam.reporthub.analytics.application;

import dev.hossam.reporthub.analytics.domain.KpiAccumulator;
import dev.hossam.reporthub.analytics.domain.KpiResult;
import dev.hossam.reporthub.analytics.domain.KpiValue;
import dev.hossam.reporthub.analytics.domain.KpiValueRepository;
import dev.hossam.reporthub.analytics.domain.Severity;
import dev.hossam.reporthub.analytics.domain.Threshold;
import dev.hossam.reporthub.datasets.application.TemplateKpisChanged;
import dev.hossam.reporthub.datasets.application.TemplateQueries;
import dev.hossam.reporthub.datasets.domain.KpiDefinition;
import dev.hossam.reporthub.datasets.domain.Template;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Keeps {@code kpi_value} equal to the KPIs of the active uploads (BR-04), with their severity
 * (BR-06). Always runs inside the caller's transaction, so stored rows and their KPIs commit or
 * roll back together.
 */
@Service
public class KpiService {

    private final TemplateQueries templates;
    private final UploadRows rows;
    private final KpiValueRepository values;

    public KpiService(TemplateQueries templates, UploadRows rows, KpiValueRepository values) {
        this.templates = templates;
        this.rows = rows;
        this.values = values;
    }

    /**
     * Replaces the KPIs of the upload's site and month with this upload's (BR-04): the previous
     * version's values go in the same transaction.
     *
     * @return the values that aren't OK, for the upload's answer
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<KpiAlert> recalculateUpload(UploadRef upload) {
        Template template = templates.find(upload.templateId());
        return replace(upload, template.kpis());
    }

    /**
     * Spec F3 D-2: KPIs of a locked template changed; their values are recalculated for every
     * stored month, inside the template update's transaction, so no value stays stale. Cost grows
     * with the stored rows (13 sites × 24 months × 3,000 rows ≈ 1 M rows, read once per change); it
     * is an admin action on a rare event.
     */
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void on(TemplateKpisChanged event) {
        Template template = templates.find(event.templateId());
        List<KpiDefinition> changed =
                template.kpis().stream()
                        .filter(k -> event.recalculateKpiIds().contains(k.id()))
                        .toList();
        if (changed.isEmpty()) {
            return;
        }
        for (UploadRef upload : rows.activeUploads(template.id())) {
            replace(upload, changed);
        }
    }

    private List<KpiAlert> replace(UploadRef upload, List<KpiDefinition> kpis) {
        List<Long> kpiIds = kpis.stream().map(KpiDefinition::id).toList();
        values.delete(upload.siteId(), upload.month(), kpiIds);
        if (kpis.isEmpty()) {
            return List.of();
        }
        Map<Long, Threshold> thresholds = values.thresholds(kpiIds);
        List<KpiAccumulator> accumulators = kpis.stream().map(KpiAccumulator::new).toList();
        List<String> keys = kpis.stream().map(KpiDefinition::columnKey).distinct().toList();
        int[] keyOf = kpis.stream().mapToInt(k -> keys.indexOf(k.columnKey())).toArray();
        rows.forEachRow(
                upload.uploadId(),
                keys,
                cells -> {
                    for (int i = 0; i < accumulators.size(); i++) {
                        accumulators.get(i).add(cells.get(keyOf[i]));
                    }
                });

        List<KpiValue> stored = new ArrayList<>();
        List<KpiAlert> alerts = new ArrayList<>();
        for (int i = 0; i < kpis.size(); i++) {
            KpiDefinition kpi = kpis.get(i);
            Optional<KpiResult> result = accumulators.get(i).result();
            if (result.isEmpty()) {
                continue; // no values in that column this month: no KPI (spec F4 §2)
            }
            Severity severity = Severity.of(result.get().value(), thresholds.get(kpi.id()));
            stored.add(
                    new KpiValue(
                            upload.uploadId(),
                            kpi.id(),
                            upload.siteId(),
                            upload.month(),
                            result.get(),
                            severity));
            if (severity != Severity.OK) {
                alerts.add(
                        new KpiAlert(
                                kpi.id(),
                                kpi.code(),
                                upload.siteId(),
                                upload.month(),
                                result.get().value(),
                                severity));
            }
        }
        values.insert(stored);
        return alerts;
    }
}
