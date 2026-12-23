package dev.hossam.reporthub.demo;

import dev.hossam.reporthub.identity.application.AccountPolicy;
import dev.hossam.reporthub.shared.error.ApiException;
import dev.hossam.reporthub.shared.error.ErrorCode;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * NFR-06 / threat model "Demo-specific rules": on the public demo nobody changes or resets a
 * password, edits a user or creates an admin, so one visitor can't lock the others out. 403 {@code
 * DEMO_RESTRICTED}. Asked by the identity services with the bound values (security review H3: no
 * URL matching or second JSON parse that could disagree with Spring). Demo profile only.
 */
@Component
@Profile("demo")
class DemoAccountPolicy implements AccountPolicy {

    @Override
    public void beforeOwnPasswordChange(long userId) {
        throw restricted();
    }

    @Override
    public void beforePasswordReset(long actorId, long userId) {
        throw restricted();
    }

    @Override
    public void beforeUserUpdate(long actorId, long userId) {
        throw restricted();
    }

    @Override
    public void beforeUserCreate(long actorId, String role) {
        if ("ADMIN".equals(role)) {
            throw restricted();
        }
    }

    private static ApiException restricted() {
        return new ApiException(ErrorCode.DEMO_RESTRICTED, "Not available in the demo.");
    }
}
