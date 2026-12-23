package dev.hossam.reporthub.identity.application;

import dev.hossam.reporthub.audit.application.AuditService;
import dev.hossam.reporthub.identity.domain.EmailAddress;
import dev.hossam.reporthub.identity.domain.PasswordPolicy;
import dev.hossam.reporthub.identity.domain.Role;
import dev.hossam.reporthub.identity.domain.User;
import dev.hossam.reporthub.identity.domain.UserChanges;
import dev.hossam.reporthub.identity.domain.UserPage;
import dev.hossam.reporthub.identity.domain.UserRepository;
import dev.hossam.reporthub.identity.domain.UserSort;
import dev.hossam.reporthub.shared.error.ApiException;
import dev.hossam.reporthub.shared.error.ErrorCode;
import dev.hossam.reporthub.shared.error.FieldProblem;
import dev.hossam.reporthub.sites.application.SiteQueries;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Admin manages users (US-01, US-16). Each use case is one transaction together with its audit
 * entry (BR-09). Rules: no self-lockout (D-6), a change of access ends the user's sessions (D-7,
 * BR-14), sites must exist and be active when newly assigned, passwords never leave this class.
 */
@Service
public class UserAdminService {

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final UserSessions sessions;
    private final SiteQueries siteQueries;
    private final AuditService audit;
    private final Clock clock;
    private final List<AccountPolicy> policies;

    public UserAdminService(
            UserRepository users,
            PasswordEncoder passwordEncoder,
            UserSessions sessions,
            SiteQueries siteQueries,
            AuditService audit,
            Clock clock,
            List<AccountPolicy> policies) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.sessions = sessions;
        this.siteQueries = siteQueries;
        this.audit = audit;
        this.clock = clock;
        this.policies = List.copyOf(policies); // none outside the demo
    }

    /** What an admin sends to create a user (contract {@code UserCreate}). */
    public record NewUser(
            String email,
            String displayName,
            Role role,
            String temporaryPassword,
            Set<Long> siteIds) {

        @Override
        public String toString() { // the password must never reach a log
            return "NewUser[email=" + email + ", role=" + role + "]";
        }
    }

    /** What an admin sends to change a user (contract {@code UserUpdate}). */
    public record UserAccess(String displayName, Role role, boolean active, Set<Long> siteIds) {}

    @Transactional(readOnly = true)
    public UserPage list(int page, int size, String sort) {
        UserSort order =
                UserSort.parse(sort)
                        .orElseThrow(() ->
                                invalid(
                                        "sort",
                                        "UNKNOWN_SORT",
                                        "Sort by displayName, email or createdAt, then asc or desc."));
        return users.findPage(page, size, order);
    }

    @Transactional
    public User create(long actorId, NewUser request) {
        if (request.role() != null) {
            policies.forEach(p -> p.beforeUserCreate(actorId, request.role().name()));
        }
        List<FieldProblem> problems = new ArrayList<>();
        Optional<EmailAddress> email = parseEmail(request.email(), problems);
        PasswordPolicy.check(request.temporaryPassword())
                .ifPresent(violation -> problems.add(passwordProblem(violation.name())));
        Set<Long> siteIds = request.role() == Role.ADMIN ? Set.of() : request.siteIds();
        checkSitesUsable(siteIds, problems);
        if (!problems.isEmpty()) {
            throw invalid(problems);
        }
        if (users.findByEmail(email.orElseThrow()).isPresent()) {
            throw duplicateEmail();
        }

        User saved;
        try {
            saved =
                    users.save(
                            User.newUser(
                                    email.get(),
                                    passwordEncoder.encode(request.temporaryPassword()),
                                    request.displayName().strip(),
                                    request.role(),
                                    siteIds,
                                    clock.instant()));
        } catch (DataIntegrityViolationException e) {
            throw duplicateEmail(); // two admins created the same email at the same moment
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("email", saved.email().value());
        details.put("displayName", saved.displayName());
        details.put("role", saved.role().name());
        details.put("siteIds", saved.siteIds().stream().sorted().toList());
        audit.record(actorId, "USER_CREATED", "USER", saved.id(), details);
        return saved;
    }

    @Transactional
    public User update(long actorId, long userId, UserAccess request) {
        policies.forEach(p -> p.beforeUserUpdate(actorId, userId));
        User current = findUser(userId);
        if (actorId == userId && (request.role() != current.role() || !request.active())) {
            throw new ApiException(
                    ErrorCode.SELF_CHANGE_NOT_ALLOWED,
                    "You can't change your own role or deactivate yourself.");
        }
        List<FieldProblem> problems = new ArrayList<>();
        if (request.role() != Role.ADMIN) {
            // Newly added sites must be active; ones already assigned may stay after deactivation
            // (the user keeps seeing that site's history, BR-08).
            Set<Long> added = new HashSet<>(request.siteIds());
            added.removeAll(current.siteIds());
            checkSitesUsable(added, problems);
        }
        if (!problems.isEmpty()) {
            throw invalid(problems);
        }

        User wanted =
                current.withAccess(
                        request.displayName().strip(),
                        request.role(),
                        request.siteIds(),
                        request.active());
        UserChanges changes = UserChanges.between(current, wanted);
        if (changes.isEmpty()) {
            return current; // nothing to save, nothing to audit
        }
        User saved = users.save(wanted);
        audit.record(actorId, "USER_UPDATED", "USER", userId, changes.asAuditDetails());
        if (changes.endsSessions()) {
            endSessionsAfterCommit(userId);
        }
        return saved;
    }

    @Transactional
    public void resetPassword(long actorId, long userId, String temporaryPassword) {
        policies.forEach(p -> p.beforePasswordReset(actorId, userId));
        User current = findUser(userId);
        if (actorId == userId) {
            throw new ApiException(
                    ErrorCode.SELF_CHANGE_NOT_ALLOWED,
                    "Change your own password from your profile, not with a reset.");
        }
        PasswordPolicy.check(temporaryPassword)
                .ifPresent(violation -> {
                    throw invalid(List.of(passwordProblem(violation.name())));
                });
        users.save(current.withTemporaryPassword(passwordEncoder.encode(temporaryPassword)));
        audit.record(actorId, "USER_PASSWORD_RESET", "USER", userId, Map.of());
        endSessionsAfterCommit(userId);
    }

    private User findUser(long userId) {
        return users.findById(userId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "User not found."));
    }

    private static Optional<EmailAddress> parseEmail(String raw, List<FieldProblem> problems) {
        try {
            return Optional.of(EmailAddress.of(raw));
        } catch (IllegalArgumentException e) {
            problems.add(
                    new FieldProblem("email", "INVALID_EMAIL", "Enter a valid email address."));
            return Optional.empty();
        }
    }

    private void checkSitesUsable(Set<Long> siteIds, List<FieldProblem> problems) {
        if (siteIds.isEmpty()) {
            return;
        }
        Set<Long> bad = siteQueries.unknownOrInactive(siteIds);
        if (!bad.isEmpty()) {
            problems.add(
                    new FieldProblem(
                            "siteIds",
                            "UNKNOWN_OR_INACTIVE_SITE",
                            "These sites don't exist or are deactivated: "
                                    + bad.stream().sorted().toList()));
        }
    }

    /**
     * D-7 / BR-14. Spring Session deletes sessions in its own transaction, so doing it now would
     * let the user sign in again before this change commits, with the old access. After the commit,
     * a new sign-in always reads the new access.
     */
    private void endSessionsAfterCommit(long userId) {
        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        sessions.endAllExcept(userId, null);
                    }
                });
    }

    private static FieldProblem passwordProblem(String code) {
        return new FieldProblem(
                "temporaryPassword", code, "At least 10 characters and at most 72 bytes.");
    }

    private static ApiException duplicateEmail() {
        return new ApiException(ErrorCode.DUPLICATE, "A user with this email already exists.");
    }

    private static ApiException invalid(String field, String code, String message) {
        return invalid(List.of(new FieldProblem(field, code, message)));
    }

    private static ApiException invalid(List<FieldProblem> problems) {
        return new ApiException(ErrorCode.VALIDATION_FAILED, "Some fields are invalid.", problems);
    }
}
