package dev.hossam.reporthub.ingestion.api;

import dev.hossam.reporthub.analytics.application.KpiAlert;
import dev.hossam.reporthub.identity.application.UserNames;
import dev.hossam.reporthub.ingestion.application.UploadService;
import dev.hossam.reporthub.ingestion.application.UploadService.Accepted;
import dev.hossam.reporthub.ingestion.application.UploadService.UploadForm;
import dev.hossam.reporthub.ingestion.domain.Upload;
import dev.hossam.reporthub.shared.security.Roles;
import dev.hossam.reporthub.shared.security.SignedInUser;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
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
    private final UserNames names;

    UploadController(UploadService uploads, UserNames names) {
        this.uploads = uploads;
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
