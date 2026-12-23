package dev.hossam.reporthub.analytics.application;

import dev.hossam.reporthub.analytics.domain.Threshold;
import dev.hossam.reporthub.analytics.domain.ThresholdRepository;
import dev.hossam.reporthub.analytics.domain.ThresholdRepository.Counts;
import dev.hossam.reporthub.analytics.domain.ThresholdRule;
import dev.hossam.reporthub.audit.application.AuditService;
import dev.hossam.reporthub.datasets.application.TemplateLocks;
import dev.hossam.reporthub.datasets.application.TemplateQueries;
import dev.hossam.reporthub.datasets.domain.KpiDefinition;
import dev.hossam.reporthub.datasets.domain.Template;
import dev.hossam.reporthub.shared.error.ApiException;
import dev.hossam.reporthub.shared.error.ErrorCode;
import dev.hossam.reporthub.shared.error.FieldProblem;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * US-13 / BR-12: one warning and one critical limit per KPI. A change takes the template's row lock
 * (the same one uploads take, spec F3 D-6), saves the threshold and judges every stored month again
 * in the same transaction, so an upload never stores a severity from a limit being replaced.
 */
@Service
public class ThresholdService {

    private static final Logger log = LoggerFactory.getLogger(ThresholdService.class);

    private final TemplateQueries templates;
    private final TemplateLocks locks;
    private final ThresholdRepository thresholds;
    private final AuditService audit;

    public ThresholdService(
            TemplateQueries templates,
            TemplateLocks locks,
            ThresholdRepository thresholds,
            AuditService audit) {
        this.templates = templates;
        this.locks = locks;
        this.thresholds = thresholds;
        this.audit = audit;
    }

    /** What an admin sends (contract {@code ThresholdInput}); checked here. */
    public record ThresholdInput(
            String direction, BigDecimal warningValue, BigDecimal criticalValue) {}

    /** One KPI with its threshold (null = none), contract {@code KpiThreshold}. */
    public record KpiThreshold(KpiDefinition kpi, Threshold threshold) {}

    /** The saved threshold and the new counts of stored months (BR-12 feedback). */
    public record Saved(KpiDefinition kpi, Threshold threshold, Counts recalculated) {}

    /**
     * Every KPI of the template, in order. Thresholds hold no site data: every role may read them.
     *
     * @throws ApiException 404 if the template doesn't exist
     */
    @Transactional(readOnly = true)
    public List<KpiThreshold> list(long templateId) {
        Template template = templates.find(templateId);
        return template.kpis().stream()
                .map(k -> new KpiThreshold(k, thresholds.find(k.id()).orElse(null)))
                .toList();
    }

    /**
     * @throws ApiException 400 VALIDATION_FAILED (REQUIRED, INVALID, WRONG_ORDER), 404 if the KPI
     *     doesn't exist
     */
    @Transactional
    public Saved set(long actorId, long kpiId, ThresholdInput input) {
        List<ThresholdRule.Violation> problems =
                ThresholdRule.check(input.direction(), input.warningValue(), input.criticalValue());
        if (!problems.isEmpty()) {
            throw new ApiException(
                    ErrorCode.VALIDATION_FAILED,
                    "Some fields are invalid.",
                    problems.stream()
                            .map(v -> new FieldProblem(v.field(), v.code(), message(v.code())))
                            .toList());
        }
        Threshold wanted =
                ThresholdRule.parse(input.direction(), input.warningValue(), input.criticalValue());
        KpiDefinition kpi = lockedKpi(kpiId);
        Optional<Threshold> old = thresholds.find(kpiId);
        if (old.isPresent() && same(old.get(), wanted)) {
            return new Saved(kpi, old.get(), thresholds.counts(kpiId)); // nothing to do
        }
        thresholds.save(kpiId, wanted);
        Counts counts = thresholds.remark(kpiId, wanted);
        audit.record(
                actorId, "THRESHOLD_UPDATED", "KPI", kpiId, details(kpi, old.orElse(null), wanted));
        log.info(
                "Threshold of KPI {} set: {} warnings, {} critical",
                kpiId,
                counts.warning(),
                counts.critical());
        return new Saved(kpi, wanted, counts);
    }

    /**
     * Spec F7 D-1: removing makes every stored month OK again; removing nothing is fine.
     *
     * @throws ApiException 404 if the KPI doesn't exist
     */
    @Transactional
    public void remove(long actorId, long kpiId) {
        KpiDefinition kpi = lockedKpi(kpiId);
        Optional<Threshold> old = thresholds.find(kpiId);
        if (old.isEmpty()) {
            return;
        }
        thresholds.delete(kpiId);
        thresholds.remark(kpiId, null);
        audit.record(actorId, "THRESHOLD_REMOVED", "KPI", kpiId, details(kpi, old.get(), null));
    }

    /** The template row lock first, then the KPI as it is under the lock (it may have gone). */
    private KpiDefinition lockedKpi(long kpiId) {
        long templateId = templates.templateOfKpi(kpiId);
        Template template = locks.lockForChange(templateId);
        return template.kpis().stream()
                .filter(k -> k.id() == kpiId)
                .findFirst()
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "KPI not found."));
    }

    private static boolean same(Threshold a, Threshold b) {
        return a.direction() == b.direction()
                && a.warning().compareTo(b.warning()) == 0
                && a.critical().compareTo(b.critical()) == 0;
    }

    private static Map<String, Object> details(KpiDefinition kpi, Threshold old, Threshold now) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("kpiCode", kpi.code());
        details.put("old", describe(old));
        details.put("new", describe(now));
        return details;
    }

    private static Map<String, Object> describe(Threshold t) {
        if (t == null) {
            return null;
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("direction", t.direction().name());
        m.put("warningValue", t.warning());
        m.put("criticalValue", t.critical());
        return m;
    }

    private static String message(String code) {
        return switch (code) {
            case "REQUIRED" -> "This field is required.";
            case "WRONG_ORDER" -> "Critical must be beyond warning in the chosen direction.";
            default -> "Not a valid value.";
        };
    }
}
