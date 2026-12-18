package dev.hossam.reporthub.identity.api;

import dev.hossam.reporthub.identity.application.SessionUser;
import dev.hossam.reporthub.identity.domain.Role;
import java.util.List;

/** The contract's {@code Me}: who is signed in, their role and sites (empty for ADMIN = all). */
record MeResponse(
        long id,
        String email,
        String displayName,
        Role role,
        boolean mustChangePassword,
        List<Long> siteIds) {

    static MeResponse from(SessionUser user) {
        return new MeResponse(
                user.id(),
                user.email(),
                user.displayName(),
                user.role(),
                user.mustChangePassword(),
                user.sortedSiteIds());
    }
}
