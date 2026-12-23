package dev.hossam.reporthub.audit.domain;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * One audit log entry (BR-09).
 *
 * @param actorId the user who did it; null = the system
 * @param action upper-case code such as {@code USER_CREATED}
 * @param entityType what kind of thing changed, e.g. {@code USER}
 * @param details facts about the change for people reading the log; never passwords, hashes or file
 *     contents (CLAUDE.md "Never")
 */
public record AuditEntry(
        Instant at,
        Long actorId,
        String action,
        String entityType,
        Long entityId,
        Map<String, ?> details) {

    private static final Pattern ACTION = Pattern.compile("^[A-Z][A-Z_]{2,49}$");

    public AuditEntry {
        Objects.requireNonNull(at, "at");
        if (action == null || !ACTION.matcher(action).matches()) {
            throw new IllegalArgumentException("audit action must look like USER_CREATED");
        }
        if (entityType == null || entityType.isBlank() || entityType.length() > 50) {
            throw new IllegalArgumentException("audit entity type is required");
        }
        // Keeps insertion order for readable JSON; allows null values (an "old" value can be null).
        details =
                details == null
                        ? Map.of()
                        : Collections.unmodifiableMap(new LinkedHashMap<>(details));
    }
}
