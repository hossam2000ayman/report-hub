package dev.hossam.reporthub.analytics.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import dev.hossam.reporthub.analytics.application.Dashboard;
import dev.hossam.reporthub.analytics.application.DashboardService;
import dev.hossam.reporthub.analytics.application.DashboardService.DashboardQuery;
import dev.hossam.reporthub.analytics.application.KpiAlert;
import dev.hossam.reporthub.analytics.domain.Threshold;
import dev.hossam.reporthub.shared.security.Roles;
import dev.hossam.reporthub.shared.security.SignedInUser;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Contract tag {@code dashboard} (spec F5 §5). Every role may call it; BR-05 is in the service. */
@RestController
@RequestMapping("/api/dashboard")
class DashboardController {

    private final DashboardService service;

    DashboardController(DashboardService service) {
        this.service = service;
    }

    /** Contract {@code ThresholdInput}. */
    record ThresholdResponse(String direction, BigDecimal warningValue, BigDecimal criticalValue) {
        static ThresholdResponse of(Threshold t) {
            return t == null
                    ? null
                    : new ThresholdResponse(t.direction().name(), t.warning(), t.critical());
        }
    }

    /** Contract {@code KpiCard}; {@code value} and {@code threshold} are null when absent. */
    record KpiCardResponse(
            long kpiId,
            String kpiCode,
            String nameEn,
            String nameAr,
            @JsonInclude(JsonInclude.Include.NON_NULL) String unit,
            BigDecimal value,
            String severity,
            ThresholdResponse threshold) {}

    record TrendPointResponse(long kpiId, String month, BigDecimal value, String severity) {}

    record SiteValueResponse(long kpiId, long siteId, BigDecimal value, String severity) {}

    record AlertResponse(
            long kpiId,
            String kpiCode,
            long siteId,
            String month,
            BigDecimal value,
            String severity) {
        static AlertResponse of(KpiAlert a) {
            return new AlertResponse(
                    a.kpiId(),
                    a.kpiCode(),
                    a.siteId(),
                    a.month().toString(),
                    a.value(),
                    a.severity().name());
        }
    }

    record MissingResponse(String month, List<Long> siteIds) {}

    /** Contract {@code Dashboard}; {@code missing} is null when no month of the period is over. */
    record DashboardResponse(
            List<KpiCardResponse> kpis,
            List<TrendPointResponse> trend,
            List<SiteValueResponse> bySite,
            List<AlertResponse> alerts,
            long totalAlerts,
            MissingResponse missing) {

        static DashboardResponse of(Dashboard d) {
            return new DashboardResponse(
                    d.kpis().stream()
                            .map(c ->
                                    new KpiCardResponse(
                                            c.kpi().id(),
                                            c.kpi().code(),
                                            c.kpi().nameEn(),
                                            c.kpi().nameAr(),
                                            c.kpi().unit(),
                                            c.value(),
                                            c.severity().name(),
                                            ThresholdResponse.of(c.threshold())))
                            .toList(),
                    d.trend().stream()
                            .map(p ->
                                    new TrendPointResponse(
                                            p.kpiId(),
                                            p.month().toString(),
                                            p.value(),
                                            p.severity().name()))
                            .toList(),
                    d.bySite().stream()
                            .map(b ->
                                    new SiteValueResponse(
                                            b.kpiId(), b.siteId(), b.value(), b.severity().name()))
                            .toList(),
                    d.alerts().stream().map(AlertResponse::of).toList(),
                    d.totalAlerts(),
                    d.missing() == null
                            ? null
                            : new MissingResponse(
                                    d.missing().month().toString(), d.missing().siteIds()));
        }
    }

    @GetMapping
    @PreAuthorize(Roles.ANY_SIGNED_IN)
    DashboardResponse get(
            @AuthenticationPrincipal SignedInUser user,
            @RequestParam(required = false) Long templateId,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(required = false) List<Long> siteIds) {
        return DashboardResponse.of(
                service.get(user, new DashboardQuery(templateId, from, to, siteIds)));
    }
}
