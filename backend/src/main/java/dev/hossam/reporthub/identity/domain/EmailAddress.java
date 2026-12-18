package dev.hossam.reporthub.identity.domain;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * A normalized email: trimmed and lower-case (US-01), so "Sara@ACME.test " and "sara@acme.test" are
 * the same account. The database enforces the same rule with {@code check (email = lower(email))}.
 */
public record EmailAddress(String value) {

    /** RFC 5321 limit for a whole address. */
    public static final int MAX_LENGTH = 254;

    // Deliberately simple: one @, no spaces, a dot in the domain. Full RFC parsing isn't worth it.
    private static final Pattern FORMAT = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");

    public EmailAddress {
        if (value == null || value.length() > MAX_LENGTH || !FORMAT.matcher(value).matches()) {
            throw new IllegalArgumentException("invalid email address");
        }
        if (!value.equals(value.toLowerCase(Locale.ROOT))) {
            throw new IllegalArgumentException("email must be lower-case; use EmailAddress.of");
        }
    }

    public static EmailAddress of(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("invalid email address");
        }
        return new EmailAddress(raw.strip().toLowerCase(Locale.ROOT));
    }

    @Override
    public String toString() {
        return value;
    }
}
