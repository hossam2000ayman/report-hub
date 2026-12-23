package dev.hossam.reporthub.identity.api;

import dev.hossam.reporthub.identity.application.SessionUser;
import dev.hossam.reporthub.identity.application.UserAdminService;
import dev.hossam.reporthub.identity.application.UserAdminService.NewUser;
import dev.hossam.reporthub.identity.application.UserAdminService.UserAccess;
import dev.hossam.reporthub.identity.domain.Role;
import dev.hossam.reporthub.identity.domain.User;
import dev.hossam.reporthub.identity.domain.UserPage;
import dev.hossam.reporthub.shared.security.Roles;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Users admin API (contract tag {@code users}); every endpoint is ADMIN only (spec F1 §5). */
@RestController
@RequestMapping("/api/users")
@PreAuthorize(Roles.ADMIN_ONLY)
class UserAdminController {

    private static final int MAX_SITES = 500;

    private final UserAdminService service;

    UserAdminController(UserAdminService service) {
        this.service = service;
    }

    @GetMapping
    UserPageResponse list(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @RequestParam(required = false) String sort) {
        UserPage result = service.list(page, size, sort);
        return new UserPageResponse(
                result.items().stream().map(UserResponse::from).toList(),
                page,
                size,
                result.totalItems());
    }

    @PostMapping
    ResponseEntity<UserResponse> create(
            @AuthenticationPrincipal SessionUser admin,
            @Valid @RequestBody CreateUserRequest body) {
        User created =
                service.create(
                        admin.id(),
                        new NewUser(
                                body.email(),
                                body.displayName(),
                                body.role(),
                                body.temporaryPassword(),
                                new LinkedHashSet<>(body.siteIds())));
        return ResponseEntity.created(URI.create("/api/users/" + created.id()))
                .body(UserResponse.from(created));
    }

    @PutMapping("/{userId}")
    UserResponse update(
            @AuthenticationPrincipal SessionUser admin,
            @PathVariable long userId,
            @Valid @RequestBody UpdateUserRequest body) {
        User updated =
                service.update(
                        admin.id(),
                        userId,
                        new UserAccess(
                                body.displayName(),
                                body.role(),
                                body.active(),
                                new LinkedHashSet<>(body.siteIds())));
        return UserResponse.from(updated);
    }

    @PostMapping("/{userId}/reset-password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void resetPassword(
            @AuthenticationPrincipal SessionUser admin,
            @PathVariable long userId,
            @Valid @RequestBody ResetPasswordRequest body) {
        service.resetPassword(admin.id(), userId, body.temporaryPassword());
    }

    /** Contract {@code UserCreate}. Password rules (10 characters, 72 bytes) live in the domain. */
    record CreateUserRequest(
            @NotBlank @Size(max = 254) String email,
            @NotBlank @Size(max = 100) String displayName,
            @NotNull Role role,
            @NotNull String temporaryPassword,
            @NotNull @Size(max = MAX_SITES) List<@NotNull Long> siteIds) {

        @Override
        public String toString() { // never print the password
            return "CreateUserRequest[email=" + email + ", role=" + role + "]";
        }
    }

    /** Contract {@code UserUpdate}. */
    record UpdateUserRequest(
            @NotBlank @Size(max = 100) String displayName,
            @NotNull Role role,
            @NotNull Boolean active,
            @NotNull @Size(max = MAX_SITES) List<@NotNull Long> siteIds) {}

    record ResetPasswordRequest(@NotNull String temporaryPassword) {

        @Override
        public String toString() {
            return "ResetPasswordRequest[***]";
        }
    }

    /** Contract {@code User}: never the password hash. */
    record UserResponse(
            long id,
            String email,
            String displayName,
            Role role,
            boolean active,
            List<Long> siteIds,
            Instant createdAt) {

        static UserResponse from(User user) {
            return new UserResponse(
                    user.id(),
                    user.email().value(),
                    user.displayName(),
                    user.role(),
                    user.active(),
                    user.siteIds().stream().sorted().toList(),
                    user.createdAt());
        }
    }

    /** Contract {@code UserPage}. */
    record UserPageResponse(List<UserResponse> items, int page, int size, long totalItems) {}
}
