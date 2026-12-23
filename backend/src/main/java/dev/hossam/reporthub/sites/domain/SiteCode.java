package dev.hossam.reporthub.sites.domain;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * A site's short code, e.g. {@code WH-03} (spec F2 D-1): trimmed and upper-cased, so " wh-03 " and
 * "WH-03" are the same site; unique; may change later (uploads point at the site id). The database
 * checks the same rule (V4).
 */
public record SiteCode(String value) {

    private static final Pattern FORMAT = Pattern.compile("^[A-Z0-9-]{2,20}$");

    public SiteCode {
        if (value == null || !FORMAT.matcher(value).matches()) {
            throw new IllegalArgumentException("site code must be 2-20 of A-Z, 0-9 or -");
        }
    }

    public static SiteCode of(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("site code is required");
        }
        return new SiteCode(raw.strip().toUpperCase(Locale.ROOT));
    }

    @Override
    public String toString() {
        return value;
    }
}
