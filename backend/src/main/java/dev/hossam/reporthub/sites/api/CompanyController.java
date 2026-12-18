package dev.hossam.reporthub.sites.api;

import dev.hossam.reporthub.shared.error.ApiException;
import dev.hossam.reporthub.shared.error.ErrorCode;
import dev.hossam.reporthub.shared.security.Roles;
import dev.hossam.reporthub.shared.security.SignedInUser;
import dev.hossam.reporthub.sites.application.CompanySettingsService;
import dev.hossam.reporthub.sites.application.CompanySettingsService.CompanyInput;
import dev.hossam.reporthub.sites.domain.CompanySettings;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.io.InputStream;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Company settings (contract tag {@code company}): everyone reads, admins change. */
@RestController
@RequestMapping("/api/company")
class CompanyController {

    private final CompanySettingsService company;

    CompanyController(CompanySettingsService company) {
        this.company = company;
    }

    @GetMapping
    @PreAuthorize(Roles.ANY_SIGNED_IN)
    CompanyResponse get() {
        return CompanyResponse.from(company.get());
    }

    @PutMapping
    @PreAuthorize(Roles.ADMIN_ONLY)
    CompanyResponse update(
            @AuthenticationPrincipal SignedInUser admin, @Valid @RequestBody CompanyRequest body) {
        return CompanyResponse.from(
                company.update(
                        admin.id(),
                        new CompanyInput(body.nameEn(), body.nameAr(), body.timezone())));
    }

    /**
     * Served with the type checked at upload (never sniffed: Spring Security sends {@code
     * X-Content-Type-Options: nosniff}); {@code no-cache} so a new logo shows at once.
     */
    @GetMapping("/logo")
    @PreAuthorize(Roles.ANY_SIGNED_IN)
    ResponseEntity<byte[]> logo() {
        return company.logo()
                .map(logo ->
                        ResponseEntity.ok()
                                .contentType(MediaType.parseMediaType(logo.contentType()))
                                .cacheControl(CacheControl.noCache().cachePrivate())
                                .body(logo.bytes()))
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "No logo uploaded."));
    }

    /** The 1 MiB limit is read with a bound, so a bigger part is never fully loaded into memory. */
    @PutMapping(path = "/logo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize(Roles.ADMIN_ONLY)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void uploadLogo(
            @AuthenticationPrincipal SignedInUser admin, @RequestPart("file") MultipartFile file)
            throws IOException {
        byte[] bytes;
        try (InputStream in = file.getInputStream()) {
            // One byte over the limit is enough to know it's too large (LogoImage.MAX_BYTES).
            bytes = in.readNBytes(1024 * 1024 + 1);
        }
        company.uploadLogo(admin.id(), bytes);
    }

    /** Contract {@code CompanyUpdate}; the real rules (trim, region zones) live in the service. */
    record CompanyRequest(
            @NotNull @Size(max = 200) String nameEn,
            @NotNull @Size(max = 200) String nameAr,
            @NotNull @Size(max = 64) String timezone) {}

    /** Contract {@code Company}. */
    record CompanyResponse(String nameEn, String nameAr, String timezone, boolean hasLogo) {

        static CompanyResponse from(CompanySettings settings) {
            return new CompanyResponse(
                    settings.nameEn(),
                    settings.nameAr(),
                    settings.timezone().getId(),
                    settings.hasLogo());
        }
    }
}
