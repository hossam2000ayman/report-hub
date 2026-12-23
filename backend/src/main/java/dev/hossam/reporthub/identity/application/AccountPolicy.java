package dev.hossam.reporthub.identity.application;

import org.springframework.modulith.NamedInterface;

/**
 * A rule that may refuse account changes, asked by the identity services with the values already
 * bound and checked (a role is a {@code Role}, never raw JSON). By default there is none and
 * everything is allowed; the public demo supplies one (NFR-06, ADR-009). Implementations throw an
 * {@code ApiException} to refuse.
 */
@NamedInterface("policy")
public interface AccountPolicy {

    /** A signed-in user changes their own password. */
    default void beforeOwnPasswordChange(long userId) {}

    /** An admin sets a temporary password for another user. */
    default void beforePasswordReset(long actorId, long userId) {}

    /** An admin changes a user's name, role, status or sites. */
    default void beforeUserUpdate(long actorId, long userId) {}

    /**
     * An admin creates a user.
     *
     * @param role {@code ADMIN}, {@code UPLOADER} or {@code VIEWER}
     */
    default void beforeUserCreate(long actorId, String role) {}
}
