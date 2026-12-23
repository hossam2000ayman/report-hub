package dev.hossam.reporthub.sites.application;

import dev.hossam.reporthub.audit.application.AuditService;
import dev.hossam.reporthub.shared.error.ApiException;
import dev.hossam.reporthub.shared.error.ErrorCode;
import dev.hossam.reporthub.shared.error.FieldProblem;
import dev.hossam.reporthub.sites.domain.CompanySettings;
import dev.hossam.reporthub.sites.domain.CompanySettingsRepository;
import dev.hossam.reporthub.sites.domain.CompanySettingsRepository.StoredLogo;
import dev.hossam.reporthub.sites.domain.CompanyTimeZone;
import dev.hossam.reporthub.sites.domain.InvalidLogoException;
import dev.hossam.reporthub.sites.domain.LogoImage;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Company names, time zone and logo (US-17). Other modules read the time zone through {@link
 * #zone()} (BR-07: F4 date checks, F5 "complete month") and the names/logo for the PDF (F6).
 */
@Service
public class CompanySettingsService {

    private static final int MAX_NAME = 120;

    private final CompanySettingsRepository company;
    private final AuditService audit;

    public CompanySettingsService(CompanySettingsRepository company, AuditService audit) {
        this.company = company;
        this.audit = audit;
    }

    /** What an admin sends (contract {@code CompanyUpdate}). */
    public record CompanyInput(String nameEn, String nameAr, String timezone) {}

    @Transactional(readOnly = true)
    public CompanySettings get() {
        return company.get();
    }

    /** BR-07: the zone every "which month is it?" question uses. */
    @Transactional(readOnly = true)
    public ZoneId zone() {
        return company.get().timezone();
    }

    @Transactional(readOnly = true)
    public Optional<StoredLogo> logo() {
        return company.logo();
    }

    /** The logo for other modules (the PDF header, F6): PNG or JPEG, checked on upload. */
    public record CompanyLogo(byte[] bytes, String contentType) {}

    @Transactional(readOnly = true)
    public Optional<CompanyLogo> companyLogo() {
        return company.logo().map(l -> new CompanyLogo(l.bytes(), l.contentType()));
    }

    @Transactional
    public CompanySettings update(long actorId, CompanyInput input) {
        List<FieldProblem> problems = new ArrayList<>();
        String nameEn = name("nameEn", input.nameEn(), problems);
        String nameAr = name("nameAr", input.nameAr(), problems);
        ZoneId zone = null;
        try {
            zone = CompanyTimeZone.parse(input.timezone());
        } catch (IllegalArgumentException e) {
            problems.add(
                    new FieldProblem(
                            "timezone",
                            "UNKNOWN_TIME_ZONE",
                            "Use a region time zone such as Africa/Cairo."));
        }
        if (!problems.isEmpty()) {
            throw new ApiException(
                    ErrorCode.VALIDATION_FAILED, "Some fields are invalid.", problems);
        }

        CompanySettings current = company.get();
        Map<String, Map<String, Object>> changes = new LinkedHashMap<>();
        compare(changes, "nameEn", current.nameEn(), nameEn);
        compare(changes, "nameAr", current.nameAr(), nameAr);
        compare(changes, "timezone", current.timezone().getId(), zone.getId());
        if (changes.isEmpty()) {
            return current;
        }
        company.updateNamesAndZone(nameEn, nameAr, zone);
        audit.record(actorId, "COMPANY_UPDATED", "COMPANY", 1L, changes);
        return company.get();
    }

    /**
     * @throws ApiException 413 FILE_TOO_LARGE, 415 UNSUPPORTED_FILE_TYPE, or 400 with field code
     *     IMAGE_TOO_LARGE; the old logo stays in every case
     */
    @Transactional
    public void uploadLogo(long actorId, byte[] bytes) {
        LogoImage logo;
        try {
            logo = LogoImage.of(bytes);
        } catch (InvalidLogoException e) {
            throw switch (e.reason()) {
                case FILE_TOO_LARGE ->
                        new ApiException(ErrorCode.FILE_TOO_LARGE, "The logo is larger than 1 MB.");
                case UNSUPPORTED_TYPE ->
                        new ApiException(
                                ErrorCode.UNSUPPORTED_FILE_TYPE, "The logo must be a PNG or JPEG.");
                case IMAGE_TOO_LARGE ->
                        new ApiException(
                                ErrorCode.VALIDATION_FAILED,
                                "The image is too large.",
                                List.of(
                                        new FieldProblem(
                                                "file",
                                                "IMAGE_TOO_LARGE",
                                                "At most 2000 × 2000 pixels.")));
            };
        }
        String oldType = company.logo().map(StoredLogo::contentType).orElse(null);
        company.saveLogo(logo);
        Map<String, Object> details = new LinkedHashMap<>(); // type and size only, never the bytes
        details.put("contentType", logo.contentType());
        details.put("bytes", bytes.length);
        details.put("width", logo.width());
        details.put("height", logo.height());
        details.put("previousContentType", oldType);
        audit.record(actorId, "COMPANY_LOGO_UPDATED", "COMPANY", 1L, details);
    }

    private static String name(String field, String raw, List<FieldProblem> problems) {
        String value = raw == null ? "" : raw.strip();
        if (value.isEmpty()) {
            problems.add(new FieldProblem(field, "REQUIRED", "This field is required."));
        } else if (value.length() > MAX_NAME) {
            problems.add(new FieldProblem(field, "TOO_LONG", "At most 120 characters."));
        }
        return value;
    }

    private static void compare(
            Map<String, Map<String, Object>> changes, String field, Object old, Object now) {
        if (!Objects.equals(old, now)) {
            changes.put(field, Map.of("old", old, "new", now));
        }
    }
}
