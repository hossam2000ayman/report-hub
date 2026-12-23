package dev.hossam.reporthub.ingestion.api;

import dev.hossam.reporthub.analytics.application.KpiAlert;
import dev.hossam.reporthub.identity.application.UserNames;
import dev.hossam.reporthub.ingestion.application.UploadQueries;
import dev.hossam.reporthub.ingestion.application.UploadService;
import dev.hossam.reporthub.ingestion.application.UploadService.Accepted;
import dev.hossam.reporthub.ingestion.application.UploadService.UploadForm;
import dev.hossam.reporthub.ingestion.domain.Upload;
import dev.hossam.reporthub.ingestion.domain.UploadRepository;
import dev.hossam.reporthub.shared.security.Roles;
import dev.hossam.reporthub.shared.security.SignedInUser;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Contract tag {@code uploads} (spec F4 §5). */
@RestController
@RequestMapping("/api/uploads")
class UploadController {

    private final UploadService uploads;
    private final UploadQueries queries;
    private final UserNames names;

    UploadController(UploadService uploads, UploadQueries queries, UserNames names) {
        this.uploads = uploads;
        this.queries = queries;
        this.names = names;
    }

    /** Contract {@code Upload}. */
    record UploadResponse(
            long id,
            long siteId,
            long templateId,
            String month,
            int version,
            String status,
            String fileName,
            long fileSize,
            int rowCount,
            String uploadedBy,
            Instant uploadedAt) {

        static UploadResponse of(Upload u, String uploadedBy) {
            return new UploadResponse(
                    u.id(),
                    u.siteId(),
                    u.templateId(),
                    u.month().toString(),
                    u.version(),
                    u.status().name(),
                    u.fileName(),
                    u.fileSize(),
                    u.rowCount(),
                    uploadedBy,
                    u.uploadedAt());
        }
    }

    /** Contract {@code Alert}. */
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

    /** Contract {@code UploadPage}. */
    record UploadPageResponse(List<UploadResponse> items, int page, int size, long totalItems) {}

    /** Contract {@code UploadResult}. */
    record UploadResultResponse(
            UploadResponse upload, boolean replacedPrevious, List<AlertResponse> alerts) {}

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize(Roles.UPLOADER_OR_ADMIN)
    ResponseEntity<UploadResultResponse> create(
            @AuthenticationPrincipal SignedInUser user,
            @RequestParam(required = false) String siteId,
            @RequestParam(required = false) String templateId,
            @RequestParam(required = false) String month,
            @RequestPart(name = "file", required = false) MultipartFile file) {
        Accepted accepted =
                uploads.accept(
                        user,
                        new UploadForm(siteId, templateId, month),
                        file == null || file.isEmpty() && file.getOriginalFilename() == null
                                ? null
                                : new Part(file));
        String uploadedBy = names.of(Set.of(user.id())).getOrDefault(user.id(), "");
        UploadResultResponse body =
                new UploadResultResponse(
                        UploadResponse.of(accepted.upload(), uploadedBy),
                        accepted.replacedPrevious(),
                        accepted.alerts().stream().map(AlertResponse::of).toList());
        return ResponseEntity.created(
                        URI.create("/api/uploads/" + accepted.upload().id() + "/history"))
                .body(body);
    }

    @GetMapping
    @PreAuthorize(Roles.ANY_SIGNED_IN)
    UploadPageResponse list(
            @AuthenticationPrincipal SignedInUser user,
            @RequestParam(required = false) Long siteId,
            @RequestParam(required = false) Long templateId,
            @RequestParam(required = false) String month,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @RequestParam(required = false) String sort) {
        UploadRepository.Page result =
                queries.list(user, siteId, templateId, month, page, size, sort);
        return new UploadPageResponse(responses(result.items()), page, size, result.totalItems());
    }

    @GetMapping("/{uploadId}/history")
    @PreAuthorize(Roles.ANY_SIGNED_IN)
    List<UploadResponse> history(
            @AuthenticationPrincipal SignedInUser user, @PathVariable long uploadId) {
        return responses(queries.history(user, uploadId));
    }

    /** One name lookup per answer, not one per upload. */
    private List<UploadResponse> responses(List<Upload> items) {
        Map<Long, String> byId =
                names.of(items.stream().map(Upload::uploadedById).collect(Collectors.toSet()));
        return items.stream()
                .map(u -> UploadResponse.of(u, byId.getOrDefault(u.uploadedById(), "")))
                .toList();
    }

    /** A browser sends an empty, nameless part when no file was chosen: that is "required". */
    private static UploadService.UploadFile chosen(MultipartFile file) {
        if (file == null) {
            return null;
        }
        String name = file.getOriginalFilename();
        if (file.isEmpty() && (name == null || name.isBlank())) {
            return null;
        }
        return new Part(file);
    }

    /** Adapts Spring's multipart file; Tomcat already holds it on disk. */
    private record Part(MultipartFile file) implements UploadService.UploadFile {
        @Override
        public String originalName() {
            return file.getOriginalFilename();
        }

        @Override
        public long size() {
            return file.getSize();
        }

        @Override
        public void copyTo(Path target) throws IOException {
            file.transferTo(target);
        }
    }
}
