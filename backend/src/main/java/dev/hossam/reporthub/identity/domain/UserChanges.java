package dev.hossam.reporthub.identity.domain;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * What an admin's update changed (pure rule). Used for the audit details (BR-09: old → new, never
 * passwords) and for D-7: a change of role, sites or status ends the user's sessions, so new access
 * applies at once; a new display name doesn't.
 */
public final class UserChanges {

    private static final Set<String> ACCESS_FIELDS = Set.of("role", "siteIds", "active");

    private final Map<String, Map<String, Object>> changes;

    private UserChanges(Map<String, Map<String, Object>> changes) {
        this.changes = Collections.unmodifiableMap(changes);
    }

    public static UserChanges between(User before, User after) {
        Map<String, Map<String, Object>> changes = new LinkedHashMap<>();
        compare(changes, "displayName", before.displayName(), after.displayName());
        compare(changes, "role", before.role().name(), after.role().name());
        compare(changes, "siteIds", sorted(before.siteIds()), sorted(after.siteIds()));
        compare(changes, "active", before.active(), after.active());
        return new UserChanges(changes);
    }

    public boolean isEmpty() {
        return changes.isEmpty();
    }

    /** D-7: role, sites or status changed, so the user's current sessions must end. */
    public boolean endsSessions() {
        return changes.keySet().stream().anyMatch(ACCESS_FIELDS::contains);
    }

    /** {@code {"role": {"old": "UPLOADER", "new": "VIEWER"}, ...}} for the audit log. */
    public Map<String, Map<String, Object>> asAuditDetails() {
        return changes;
    }

    private static void compare(
            Map<String, Map<String, Object>> changes, String field, Object old, Object now) {
        if (!Objects.equals(old, now)) {
            changes.put(field, Map.of("old", old, "new", now));
        }
    }

    private static java.util.List<Long> sorted(Set<Long> ids) {
        return ids.stream().sorted().toList();
    }
}
