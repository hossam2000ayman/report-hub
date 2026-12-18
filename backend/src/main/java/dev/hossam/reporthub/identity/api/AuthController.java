package dev.hossam.reporthub.identity.api;

import dev.hossam.reporthub.identity.application.LoginAttemptLimiter;
import dev.hossam.reporthub.identity.application.PasswordChangeService;
import dev.hossam.reporthub.identity.application.SessionUser;
import dev.hossam.reporthub.identity.domain.PasswordPolicy;
import dev.hossam.reporthub.identity.domain.User;
import dev.hossam.reporthub.shared.error.TooManyAttemptsException;
import dev.hossam.reporthub.shared.security.Roles;
import dev.hossam.reporthub.shared.security.SessionAttributes;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Sign in and "who am I" (US-02). Sign-in follows the Spring Security 7 docs for a login endpoint
 * in a controller (decision P-4). Because it doesn't run inside Spring's login filters, it does the
 * two safety steps those filters would do, explicitly: new session id and new CSRF token.
 */
@RestController
@RequestMapping("/api")
class AuthController {

    private final AuthenticationManager authenticationManager;
    private final CsrfTokenRepository csrfTokenRepository;
    private final Clock clock;
    private final PasswordChangeService passwordChangeService;
    private final LoginAttemptLimiter loginAttemptLimiter;
    private final SecurityContextRepository securityContextRepository =
            new HttpSessionSecurityContextRepository();
    private final SecurityContextHolderStrategy contextHolder =
            SecurityContextHolder.getContextHolderStrategy();

    AuthController(
            AuthenticationManager authenticationManager,
            CsrfTokenRepository csrfTokenRepository,
            Clock clock,
            PasswordChangeService passwordChangeService,
            LoginAttemptLimiter loginAttemptLimiter) {
        this.authenticationManager = authenticationManager;
        this.csrfTokenRepository = csrfTokenRepository;
        this.clock = clock;
        this.passwordChangeService = passwordChangeService;
        this.loginAttemptLimiter = loginAttemptLimiter;
    }

    @PostMapping("/auth/login")
    MeResponse login(
            @Valid @RequestBody LoginRequest body,
            HttpServletRequest request,
            HttpServletResponse response) {
        // No stored password is over 72 bytes (D-3), so this can never match; BCrypt never sees it.
        // Rejected before the rate limiter on purpose: it isn't a guess, and counting these cheap
        // requests would let someone churn the limiter's memory (security review).
        if (body.password().getBytes(StandardCharsets.UTF_8).length > PasswordPolicy.MAX_BYTES) {
            throw new BadCredentialsException("password too long");
        }

        // Rate limit (spec F1 §3). The client IP is Tomcat's, after the trusted proxy's
        // X-Forwarded-For entry was applied (P-10); never a header value read here directly.
        // The attempt counts as a failure from here on; a right password clears it below.
        String clientIp = request.getRemoteAddr();
        loginAttemptLimiter
                .tryAttempt(body.email(), clientIp)
                .ifPresent(remaining -> {
                    throw new TooManyAttemptsException(remaining);
                });

        Authentication authentication =
                authenticationManager.authenticate(
                        UsernamePasswordAuthenticationToken.unauthenticated(
                                body.email(), body.password()));
        loginAttemptLimiter.recordSuccess(body.email(), clientIp);
        SessionUser user = (SessionUser) authentication.getPrincipal();

        // 1. Session fixation: an id that existed before sign-in must not be valid after it.
        if (request.getSession(false) != null) {
            request.changeSessionId();
        }
        // 2. A fresh CSRF token for the signed-in session (the response sets the new cookie).
        CsrfToken newToken = csrfTokenRepository.generateToken(request);
        csrfTokenRepository.saveToken(newToken, request, response);

        // 3. Remember the user in the session (stored in PostgreSQL by Spring Session).
        SecurityContext context = contextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        contextHolder.setContext(context);
        securityContextRepository.saveContext(context, request, response);

        HttpSession session = request.getSession();
        session.setAttribute(SessionAttributes.SIGNED_IN_AT, clock.instant());
        // P-5: index sessions by user id, so F1.3 can end all sessions of one user (BR-14).
        session.setAttribute(
                FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME,
                String.valueOf(user.id()));
        return MeResponse.from(user);
    }

    @GetMapping("/me")
    @PreAuthorize(Roles.ANY_SIGNED_IN)
    MeResponse me(@AuthenticationPrincipal SessionUser user) {
        return MeResponse.from(user);
    }

    /**
     * Change one's own password (spec F1 §2). Other sessions end; this one stays and is updated, so
     * GET /me shows mustChangePassword = false at once and the temporary-password lock lifts.
     */
    @PutMapping("/me/password")
    @PreAuthorize(Roles.ANY_SIGNED_IN)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void changeMyPassword(
            @AuthenticationPrincipal SessionUser me,
            @Valid @RequestBody ChangePasswordRequest body,
            HttpServletRequest request,
            HttpServletResponse response) {
        String thisSession = request.getSession().getId();
        User updated =
                passwordChangeService.changeOwnPassword(
                        me.id(), body.currentPassword(), body.newPassword(), thisSession);

        SessionUser refreshed = SessionUser.from(updated);
        refreshed.eraseCredentials();
        SecurityContext context = contextHolder.createEmptyContext();
        context.setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(
                        refreshed, null, refreshed.getAuthorities()));
        contextHolder.setContext(context);
        securityContextRepository.saveContext(context, request, response);
    }
}
