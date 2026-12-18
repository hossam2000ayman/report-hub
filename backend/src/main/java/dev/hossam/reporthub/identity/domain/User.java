package dev.hossam.reporthub.identity.domain;

import java.time.Instant;
import java.util.Set;

/**
 * A ReportHub user. Pure domain: no JPA here (decision P-1); {@code infra.UserEntity} maps it to
 * the {@code app_user} and {@code user_site} tables.
 *
 * @param id null until saved
 * @param passwordHash BCrypt hash, never the plain password (NFR-04)
 * @param siteIds sites the user may see; always empty for ADMIN, who sees all (BR-05)
 */
public record User(
        Long id,
        EmailAddress email,
        String passwordHash,
        String displayName,
        Role role,
        boolean active,
        boolean mustChangePassword,
        Set<Long> siteIds,
        Instant createdAt) {

    public User {
        siteIds = role == Role.ADMIN ? Set.of() : Set.copyOf(siteIds);
    }

    /** A new account created by an admin (US-01) or the bootstrap (D-2): temporary password. */
    public static User newUser(
            EmailAddress email,
            String passwordHash,
            String displayName,
            Role role,
            Set<Long> siteIds,
            Instant now) {
        return new User(null, email, passwordHash, displayName, role, true, true, siteIds, now);
    }

    /** The user chose their own password: the temporary-password lock is lifted. */
    public User withNewPassword(String newPasswordHash) {
        return new User(
                id, email, newPasswordHash, displayName, role, active, false, siteIds, createdAt);
    }

    /**
     * An admin changed the user's name, role, sites or status (US-16). Becoming ADMIN clears the
     * site list (the constructor rule: admins see all).
     */
    public User withAccess(
            String newDisplayName, Role newRole, Set<Long> newSiteIds, boolean newActive) {
        return new User(
                id,
                email,
                passwordHash,
                newDisplayName,
                newRole,
                newActive,
                mustChangePassword,
                newSiteIds,
                createdAt);
    }

    /** An admin reset the password (US-16): it is temporary again and must be changed first. */
    public User withTemporaryPassword(String temporaryPasswordHash) {
        return new User(
                id,
                email,
                temporaryPasswordHash,
                displayName,
                role,
                active,
                true,
                siteIds,
                createdAt);
    }

    /** Keeps the hash out of logs and exception messages. */
    @Override
    public String toString() {
        return "User[id=" + id + ", email=" + email + ", role=" + role + ", active=" + active + "]";
    }
}
