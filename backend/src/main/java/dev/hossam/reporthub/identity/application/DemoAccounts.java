package dev.hossam.reporthub.identity.application;

import dev.hossam.reporthub.audit.application.AuditService;
import dev.hossam.reporthub.identity.domain.EmailAddress;
import dev.hossam.reporthub.identity.domain.PasswordPolicy;
import dev.hossam.reporthub.identity.domain.Role;
import dev.hossam.reporthub.identity.domain.User;
import dev.hossam.reporthub.identity.domain.UserRepository;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.springframework.context.annotation.Profile;
import org.springframework.modulith.NamedInterface;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Demo accounts for the demo seed (spec F5 §6, ADR-009): a known password that doesn't have to be
 * changed. The bean exists only in the {@code local} and {@code demo} profiles, so production has
 * no way to create such an account.
 */
@Service
@Profile({"local", "demo"})
@NamedInterface("demo")
public class DemoAccounts {

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final AuditService audit;
    private final Clock clock;
    private final UserSessions sessions;

    public DemoAccounts(
            UserRepository users,
            PasswordEncoder passwordEncoder,
            AuditService audit,
            Clock clock,
            UserSessions sessions) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.audit = audit;
        this.clock = clock;
        this.sessions = sessions;
    }

    /**
     * Security review (H3): a demo seeded before the admin had its own secret still opens with the
     * public password. If {@code email} still matches {@code publicPassword}, its password becomes
     * {@code newPassword} and its sessions end.
     *
     * @return true if the password was rotated
     */
    @Transactional
    public boolean rotateIfStillPublic(String email, String publicPassword, String newPassword) {
        var user = users.findByEmail(EmailAddress.of(email));
        if (user.isEmpty() || !passwordEncoder.matches(publicPassword, user.get().passwordHash())) {
            return false;
        }
        users.save(user.get().withNewPassword(passwordEncoder.encode(newPassword)));
        sessions.endAllExcept(user.get().id(), null);
        audit.record(
                null, "USER_PASSWORD_RESET", "USER", user.get().id(), Map.of("source", "demo"));
        return true;
    }

    /**
     * @param role {@code ADMIN}, {@code UPLOADER} or {@code VIEWER}
     * @return the new user's id
     * @throws IllegalArgumentException if the password breaks the policy (the message never holds
     *     it) or the email is taken
     */
    @Transactional
    public long create(
            String email, String displayName, String role, Set<Long> siteIds, String password) {
        PasswordPolicy.check(password)
                .ifPresent(v -> {
                    throw new IllegalArgumentException("The demo password breaks the policy: " + v);
                });
        EmailAddress address = EmailAddress.of(email);
        if (users.findByEmail(address).isPresent()) {
            throw new IllegalArgumentException("Demo user exists already: " + email);
        }
        Role r = Role.valueOf(role);
        User draft =
                User.newUser(
                        address,
                        passwordEncoder.encode(password),
                        displayName,
                        r,
                        r == Role.ADMIN ? Set.of() : siteIds,
                        clock.instant());
        User saved =
                users.save(
                        new User(
                                null,
                                draft.email(),
                                draft.passwordHash(),
                                draft.displayName(),
                                r,
                                true,
                                false, // demo password: no change at first sign-in
                                draft.siteIds(),
                                draft.createdAt()));
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("email", address.value());
        details.put("role", r.name());
        details.put("source", "demo");
        audit.record(null, "USER_CREATED", "USER", saved.id(), details);
        return saved.id();
    }
}
