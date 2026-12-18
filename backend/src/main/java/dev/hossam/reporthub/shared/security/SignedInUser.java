package dev.hossam.reporthub.shared.security;

import java.util.Set;

/**
 * What any module may know about the signed-in user (decision P-9). The identity module's principal
 * implements it, so other modules read the current user from here without depending on {@code
 * identity}'s internals.
 */
public interface SignedInUser {

    long id();

    /** {@link Roles#ADMIN}, {@link Roles#UPLOADER} or {@link Roles#VIEWER}. */
    String roleName();

    /** Sites the user may see; empty for ADMIN, who sees all (BR-05). */
    Set<Long> siteIds();

    /** True until a temporary password is changed (spec F1 §3). */
    boolean mustChangePassword();
}
