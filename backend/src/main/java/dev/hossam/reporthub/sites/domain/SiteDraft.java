package dev.hossam.reporthub.sites.domain;

import dev.hossam.reporthub.shared.error.FieldProblem;
import java.util.ArrayList;
import java.util.List;

/**
 * A site as an admin wants it (create or update), already checked and normalised (US-03, spec F2 §2
 * edge cases): code per {@link SiteCode}, names trimmed 1–120 characters, city trimmed ≤ 80 or null
 * when blank.
 */
public record SiteDraft(SiteCode code, String nameEn, String nameAr, String city, boolean active) {

    public static final int MAX_NAME = 120;
    public static final int MAX_CITY = 80;

    /**
     * @throws InvalidSiteException listing every problem at once, so the form can show them all
     */
    public static SiteDraft parse(
            String code, String nameEn, String nameAr, String city, boolean active) {
        List<FieldProblem> problems = new ArrayList<>();
        SiteCode siteCode = null;
        try {
            siteCode = SiteCode.of(code);
        } catch (IllegalArgumentException e) {
            problems.add(
                    new FieldProblem(
                            "code",
                            "INVALID_CODE",
                            "2 to 20 letters A-Z, digits or -, e.g. WH-03."));
        }
        String en = requiredName("nameEn", nameEn, problems);
        String ar = requiredName("nameAr", nameAr, problems);
        String cityValue = trimToNull(city);
        if (cityValue != null && cityValue.length() > MAX_CITY) {
            problems.add(new FieldProblem("city", "TOO_LONG", "At most 80 characters."));
        }
        if (!problems.isEmpty()) {
            throw new InvalidSiteException(problems);
        }
        return new SiteDraft(siteCode, en, ar, cityValue, active);
    }

    private static String requiredName(String field, String raw, List<FieldProblem> problems) {
        String value = trimToNull(raw);
        if (value == null) {
            problems.add(new FieldProblem(field, "REQUIRED", "This field is required."));
        } else if (value.length() > MAX_NAME) {
            problems.add(new FieldProblem(field, "TOO_LONG", "At most 120 characters."));
        }
        return value;
    }

    private static String trimToNull(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return raw.strip();
    }
}
