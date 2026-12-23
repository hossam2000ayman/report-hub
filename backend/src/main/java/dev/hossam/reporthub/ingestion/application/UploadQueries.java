package dev.hossam.reporthub.ingestion.application;

import dev.hossam.reporthub.ingestion.domain.Upload;
import dev.hossam.reporthub.ingestion.domain.UploadRepository;
import dev.hossam.reporthub.ingestion.domain.UploadRepository.Filter;
import dev.hossam.reporthub.ingestion.domain.UploadRepository.Page;
import dev.hossam.reporthub.ingestion.domain.UploadSort;
import dev.hossam.reporthub.shared.error.ApiException;
import dev.hossam.reporthub.shared.error.ErrorCode;
import dev.hossam.reporthub.shared.error.FieldProblem;
import dev.hossam.reporthub.shared.security.Roles;
import dev.hossam.reporthub.shared.security.SignedInUser;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read side of uploads (US-08). BR-05: a non-admin sees only their sites' uploads; the filter is in
 * the query. An upload they can't see answers 404, like a missing one (spec F4 D-11).
 */
@Service
@Transactional(readOnly = true)
public class UploadQueries {

    private static final Pattern MONTH = Pattern.compile("\\d{4}-(0[1-9]|1[0-2])");

    private final UploadRepository uploads;

    public UploadQueries(UploadRepository uploads) {
        this.uploads = uploads;
    }

    public Page list(
            SignedInUser user,
            Long siteId,
            Long templateId,
            String month,
            int page,
            int size,
            String sort) {
        UploadSort order =
                UploadSort.parse(sort)
                        .orElseThrow(() ->
                                invalid(
                                        "sort",
                                        "UNKNOWN_SORT",
                                        "Sort by uploadedAt, month or siteId, then asc or desc."));
        YearMonth period = month == null || month.isBlank() ? null : month(month);
        return uploads.findActive(
                new Filter(siteId, templateId, period), visibleSites(user), page, size, order);
    }

    /** Every version of the upload's site, template and month, newest first. */
    public List<Upload> history(SignedInUser user, long uploadId) {
        Upload upload =
                uploads.findById(uploadId)
                        .filter(u -> canSee(user, u.siteId()))
                        .orElseThrow(
                                () -> new ApiException(ErrorCode.NOT_FOUND, "Upload not found."));
        return uploads.versions(upload.siteId(), upload.templateId(), upload.month());
    }

    private static boolean canSee(SignedInUser user, long siteId) {
        return Roles.ADMIN.equals(user.roleName()) || user.siteIds().contains(siteId);
    }

    private static java.util.Set<Long> visibleSites(SignedInUser user) {
        return Roles.ADMIN.equals(user.roleName()) ? null : user.siteIds();
    }

    private static YearMonth month(String raw) {
        if (MONTH.matcher(raw.strip()).matches()) {
            try {
                return YearMonth.parse(raw.strip());
            } catch (DateTimeParseException e) {
                // reported below
            }
        }
        throw invalid("month", "INVALID", "Use the format 2026-10.");
    }

    private static ApiException invalid(String field, String code, String message) {
        return new ApiException(
                ErrorCode.VALIDATION_FAILED,
                "Some parameters are invalid.",
                List.of(new FieldProblem(field, code, message)));
    }
}
