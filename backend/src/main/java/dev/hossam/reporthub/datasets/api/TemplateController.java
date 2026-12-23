package dev.hossam.reporthub.datasets.api;

import dev.hossam.reporthub.datasets.application.EmptyTemplateService;
import dev.hossam.reporthub.datasets.application.EmptyTemplateService.TemplateFile;
import dev.hossam.reporthub.datasets.application.TemplateAdminService;
import dev.hossam.reporthub.datasets.application.TemplateAdminService.TemplateInput;
import dev.hossam.reporthub.datasets.application.TemplateQueries;
import dev.hossam.reporthub.datasets.domain.HeaderLanguage;
import dev.hossam.reporthub.datasets.domain.KpiDefinition;
import dev.hossam.reporthub.datasets.domain.Template;
import dev.hossam.reporthub.datasets.domain.TemplateColumn;
import dev.hossam.reporthub.datasets.domain.TemplateSummary;
import dev.hossam.reporthub.shared.security.Roles;
import dev.hossam.reporthub.shared.security.SignedInUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.util.LinkedHashSet;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Dataset templates (contract tag {@code templates}): everyone signed in reads (uploaders need the
 * columns, viewers the KPI names); admins create and change them.
 */
@RestController
@RequestMapping("/api/templates")
class TemplateController {

    private static final MediaType XLSX =
            MediaType.parseMediaType(
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final TemplateQueries queries;
    private final TemplateAdminService admin;
    private final EmptyTemplateService emptyTemplates;

    TemplateController(
            TemplateQueries queries,
            TemplateAdminService admin,
            EmptyTemplateService emptyTemplates) {
        this.queries = queries;
        this.admin = admin;
        this.emptyTemplates = emptyTemplates;
    }

    @GetMapping
    @PreAuthorize(Roles.ANY_SIGNED_IN)
    List<SummaryResponse> list(@AuthenticationPrincipal SignedInUser user) {
        return queries.list(user).stream().map(SummaryResponse::from).toList();
    }

    @GetMapping("/{templateId}")
    @PreAuthorize(Roles.ANY_SIGNED_IN)
    TemplateResponse get(
            @AuthenticationPrincipal SignedInUser user, @PathVariable long templateId) {
        return TemplateResponse.from(queries.get(user, templateId));
    }

    /**
     * The empty Excel file to fill in (US-05), headers in English or Arabic. Everyone signed in may
     * download it (uploaders above all); it holds no data.
     */
    @GetMapping("/{templateId}/excel-template")
    @PreAuthorize(Roles.ANY_SIGNED_IN)
    ResponseEntity<byte[]> excelTemplate(
            @PathVariable long templateId,
            @RequestParam(defaultValue = "en") @Pattern(regexp = "en|ar") String lang) {
        TemplateFile file =
                emptyTemplates.download(
                        templateId, lang.equals("ar") ? HeaderLanguage.AR : HeaderLanguage.EN);
        return ResponseEntity.ok()
                .contentType(XLSX)
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment()
                                .filename(file.fileName())
                                .build()
                                .toString())
                .cacheControl(CacheControl.noCache().cachePrivate())
                .body(file.bytes());
    }

    @PostMapping
    @PreAuthorize(Roles.ADMIN_ONLY)
    ResponseEntity<TemplateResponse> create(
            @AuthenticationPrincipal SignedInUser user, @Valid @RequestBody TemplateRequest body) {
        Template created = admin.create(user.id(), body.toInput());
        return ResponseEntity.created(URI.create("/api/templates/" + created.id()))
                .body(TemplateResponse.from(created));
    }

    /** Columns are refused with 409 TEMPLATE_LOCKED once the template has uploads (BR-11). */
    @PutMapping("/{templateId}")
    @PreAuthorize(Roles.ADMIN_ONLY)
    TemplateResponse update(
            @AuthenticationPrincipal SignedInUser user,
            @PathVariable long templateId,
            @Valid @RequestBody TemplateRequest body) {
        return TemplateResponse.from(admin.update(user.id(), templateId, body.toInput()));
    }

    /**
     * Contract {@code TemplateInput}. Only presence and outer bounds here (so a huge body is
     * refused early); every business rule lives in {@code TemplateDefinition}, reported with field
     * paths.
     */
    record TemplateRequest(
            @NotNull @Size(max = 200) String nameEn,
            @NotNull @Size(max = 200) String nameAr,
            @NotNull @Size(max = 100) List<@NotNull TemplateColumn> columns,
            @NotNull @Size(max = 100) List<@NotNull KpiDefinition> kpis,
            @NotNull @Size(max = 1000) List<@NotNull Long> siteIds) {

        TemplateInput toInput() {
            return new TemplateInput(nameEn, nameAr, columns, kpis, new LinkedHashSet<>(siteIds));
        }
    }

    /** Contract {@code TemplateSummary}. */
    record SummaryResponse(
            long id,
            String nameEn,
            String nameAr,
            boolean locked,
            List<Long> siteIds,
            int columnCount,
            int kpiCount) {

        static SummaryResponse from(TemplateSummary t) {
            return new SummaryResponse(
                    t.id(),
                    t.nameEn(),
                    t.nameAr(),
                    t.locked(),
                    t.siteIds().stream().sorted().toList(),
                    t.columnCount(),
                    t.kpiCount());
        }
    }

    /** Contract {@code Template}: the summary plus columns (in order), KPIs and sites. */
    record TemplateResponse(
            long id,
            String nameEn,
            String nameAr,
            boolean locked,
            List<Long> siteIds,
            int columnCount,
            int kpiCount,
            List<TemplateColumn> columns,
            List<KpiDefinition> kpis) {

        static TemplateResponse from(Template t) {
            return new TemplateResponse(
                    t.id(),
                    t.nameEn(),
                    t.nameAr(),
                    t.locked(),
                    t.siteIds().stream().sorted().toList(),
                    t.columns().size(),
                    t.kpis().size(),
                    t.columns(),
                    t.kpis());
        }
    }
}
