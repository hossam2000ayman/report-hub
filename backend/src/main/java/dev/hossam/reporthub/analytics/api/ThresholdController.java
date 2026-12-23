package dev.hossam.reporthub.analytics.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import dev.hossam.reporthub.analytics.application.ThresholdService;
import dev.hossam.reporthub.analytics.application.ThresholdService.Saved;
import dev.hossam.reporthub.analytics.application.ThresholdService.ThresholdInput;
import dev.hossam.reporthub.analytics.domain.Threshold;
import dev.hossam.reporthub.datasets.domain.KpiDefinition;
import dev.hossam.reporthub.shared.error.ApiException;
import dev.hossam.reporthub.shared.error.ErrorCode;
import dev.hossam.reporthub.shared.error.FieldProblem;
import dev.hossam.reporthub.shared.security.Roles;
import dev.hossam.reporthub.shared.security.SignedInUser;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Contract tag {@code thresholds} (spec F7 §5). Reading: every role; changing: ADMIN only. */
@RestController
@RequestMapping("/api/thresholds")
class ThresholdController {

    private final ThresholdService service;

    ThresholdController(ThresholdService service) {
        this.service = service;
    }

    record ThresholdBody(String direction, BigDecimal warningValue, BigDecimal criticalValue) {
        static ThresholdBody of(Threshold t) {
            return t == null
                    ? null
                    : new ThresholdBody(t.direction().name(), t.warning(), t.critical());
        }
    }

    /** Contract {@code KpiThreshold}. */
    record KpiThresholdResponse(
            long kpiId,
            String kpiCode,
            String nameEn,
            String nameAr,
            @JsonInclude(JsonInclude.Include.NON_NULL) String unit,
            ThresholdBody threshold) {
        static KpiThresholdResponse of(KpiDefinition k, Threshold t) {
            return new KpiThresholdResponse(
                    k.id(), k.code(), k.nameEn(), k.nameAr(), k.unit(), ThresholdBody.of(t));
        }
    }

    record Recalculated(long warning, long critical) {}

    /** Contract {@code ThresholdSaved}: the KPI threshold plus BR-12's new counts. */
    record SavedResponse(
            long kpiId,
            String kpiCode,
            String nameEn,
            String nameAr,
            @JsonInclude(JsonInclude.Include.NON_NULL) String unit,
            ThresholdBody threshold,
            Recalculated recalculated) {
        static SavedResponse of(Saved s) {
            KpiDefinition k = s.kpi();
            return new SavedResponse(
                    k.id(),
                    k.code(),
                    k.nameEn(),
                    k.nameAr(),
                    k.unit(),
                    ThresholdBody.of(s.threshold()),
                    new Recalculated(s.recalculated().warning(), s.recalculated().critical()));
        }
    }

    @GetMapping
    @PreAuthorize(Roles.ANY_SIGNED_IN)
    List<KpiThresholdResponse> list(@RequestParam(required = false) Long templateId) {
        if (templateId == null) {
            throw new ApiException(
                    ErrorCode.VALIDATION_FAILED,
                    "Some parameters are invalid.",
                    List.of(new FieldProblem("templateId", "REQUIRED", "Choose a template.")));
        }
        return service.list(templateId).stream()
                .map(t -> KpiThresholdResponse.of(t.kpi(), t.threshold()))
                .toList();
    }

    @PutMapping("/{kpiId}")
    @PreAuthorize(Roles.ADMIN_ONLY)
    SavedResponse set(
            @AuthenticationPrincipal SignedInUser user,
            @PathVariable long kpiId,
            @RequestBody ThresholdBody body) {
        return SavedResponse.of(
                service.set(
                        user.id(),
                        kpiId,
                        new ThresholdInput(
                                body.direction(), body.warningValue(), body.criticalValue())));
    }

    @DeleteMapping("/{kpiId}")
    @PreAuthorize(Roles.ADMIN_ONLY)
    ResponseEntity<Void> remove(
            @AuthenticationPrincipal SignedInUser user, @PathVariable long kpiId) {
        service.remove(user.id(), kpiId);
        return ResponseEntity.noContent().build();
    }
}
