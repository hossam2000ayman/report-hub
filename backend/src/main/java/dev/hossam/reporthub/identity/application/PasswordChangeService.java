package dev.hossam.reporthub.identity.application;

import dev.hossam.reporthub.identity.domain.PasswordPolicy;
import dev.hossam.reporthub.identity.domain.User;
import dev.hossam.reporthub.identity.domain.UserRepository;
import dev.hossam.reporthub.shared.error.ApiException;
import dev.hossam.reporthub.shared.error.ErrorCode;
import dev.hossam.reporthub.shared.error.FieldProblem;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * A user changes their own password (spec F1 §2 "Temporary password"). Afterwards the
 * temporary-password lock is lifted and the user's other sessions end, so a password someone else
 * knew (the temporary one) can't keep a session alive.
 */
@Service
public class PasswordChangeService {

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final UserSessions sessions;
    private final List<AccountPolicy> policies;

    public PasswordChangeService(
            UserRepository users,
            PasswordEncoder passwordEncoder,
            UserSessions sessions,
            List<AccountPolicy> policies) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.sessions = sessions;
        this.policies = List.copyOf(policies); // none outside the demo
    }

    /**
     * @return the updated user, so the caller can refresh the current session
     * @throws ApiException 400 VALIDATION_FAILED with the field and reason
     */
    public User changeOwnPassword(
            long userId, String currentPassword, String newPassword, String currentSessionId) {
        User user = users.findById(userId).orElseThrow(); // signed in, so the user exists
        policies.forEach(p -> p.beforeOwnPasswordChange(userId));

        // Over 72 bytes can't be the stored password (D-3), and BCrypt never sees it.
        boolean currentIsRight =
                currentPassword.getBytes(StandardCharsets.UTF_8).length <= PasswordPolicy.MAX_BYTES
                        && passwordEncoder.matches(currentPassword, user.passwordHash());
        if (!currentIsRight) {
            throw invalid("currentPassword", "WRONG_PASSWORD", "Current password is incorrect.");
        }
        PasswordPolicy.check(newPassword)
                .ifPresent(violation -> {
                    throw invalid(
                            "newPassword",
                            violation.name(),
                            "At least 10 characters and at most 72 bytes.");
                });
        if (newPassword.equals(currentPassword)) {
            throw invalid(
                    "newPassword",
                    "SAME_AS_CURRENT",
                    "Choose a password different from the current one.");
        }

        User updated = users.save(user.withNewPassword(passwordEncoder.encode(newPassword)));
        sessions.endAllExcept(userId, currentSessionId);
        return updated;
    }

    private static ApiException invalid(String field, String code, String message) {
        return new ApiException(
                ErrorCode.VALIDATION_FAILED,
                "Some fields are invalid.",
                List.of(new FieldProblem(field, code, message)));
    }
}
