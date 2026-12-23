package dev.hossam.reporthub.reporting.api;

import dev.hossam.reporthub.reporting.application.ReportService;
import dev.hossam.reporthub.reporting.application.ReportService.Report;
import dev.hossam.reporthub.reporting.application.ReportService.ReportRequest;
import dev.hossam.reporthub.shared.security.Roles;
import dev.hossam.reporthub.shared.security.SignedInUser;
import java.util.List;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Contract tag {@code reports} (spec F6 §5). Every role; BR-05 through the dashboard's rules. */
@RestController
@RequestMapping("/api/reports")
class ReportController {

    private final ReportService reports;

    ReportController(ReportService reports) {
        this.reports = reports;
    }

    /** Contract {@code ReportRequest}. */
    record ReportBody(Long templateId, String from, String to, List<Long> siteIds, String lang) {}

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(Roles.ANY_SIGNED_IN)
    ResponseEntity<byte[]> generate(
            @AuthenticationPrincipal SignedInUser user, @RequestBody ReportBody body) {
        Report report =
                reports.generate(
                        user,
                        new ReportRequest(
                                body.templateId(),
                                body.from(),
                                body.to(),
                                body.siteIds(),
                                body.lang()));
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment()
                                .filename(report.fileName())
                                .build()
                                .toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store") // personal data: never cached
                .body(report.pdf());
    }
}
