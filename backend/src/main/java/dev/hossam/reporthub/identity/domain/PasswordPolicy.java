package dev.hossam.reporthub.identity.domain;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * Rules for a new password (NFR-04, decision D-3).
 *
 * <p>BCrypt only reads the first 72 bytes. Without this check, two passwords that differ only after
 * byte 72 would both be accepted. Arabic letters are 2 bytes each in UTF-8, so the limit is counted
 * in bytes, not characters.
 */
public final class PasswordPolicy {

    public static final int MIN_CHARACTERS = 10;
    public static final int MAX_BYTES = 72;

    private PasswordPolicy() {}

    public static Optional<PasswordViolation> check(String raw) {
        if (raw == null || raw.codePointCount(0, raw.length()) < MIN_CHARACTERS) {
            return Optional.of(PasswordViolation.TOO_SHORT);
        }
        if (raw.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            return Optional.of(PasswordViolation.TOO_LONG);
        }
        return Optional.empty();
    }
}
