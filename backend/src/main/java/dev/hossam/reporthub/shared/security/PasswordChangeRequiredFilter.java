package dev.hossam.reporthub.shared.security;

import dev.hossam.reporthub.shared.error.ApiException;
import dev.hossam.reporthub.shared.error.ErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.util.UrlPathHelper;

/**
 * Spec F1 §3: a user with a temporary password may only ask who they are, change the password or
 * sign out. Every other {@code /api} call gets 403 PASSWORD_CHANGE_REQUIRED; the SPA reacts by
 * showing the change-password page. Pages outside {@code /api} still load (the SPA itself).
 *
 * <p>Exact method + path, not prefixes, so e.g. {@code GET /api/me/password} stays blocked. Not a
 * Spring bean on purpose (Boot would also register it as a plain servlet filter).
 *
 * <p>The path is the <em>decoded</em> one Spring MVC routes on, never the raw URI: otherwise {@code
 * /%61pi/users} would skip this check and still reach {@code /api/users}. Decoding is safe here
 * because Spring Security's firewall already rejects encoded {@code /}, {@code ;}, {@code %} and
 * {@code .} before this filter runs.
 */
class PasswordChangeRequiredFilter extends OncePerRequestFilter {

    private static final Set<String> ALLOWED =
            Set.of(
                    "GET /api/me",
                    "PUT /api/me/password",
                    "POST /api/auth/logout",
                    "POST /api/auth/login"); // signing in again must always work

    private final HandlerExceptionResolver resolver;

    PasswordChangeRequiredFilter(HandlerExceptionResolver resolver) {
        this.resolver = resolver;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = UrlPathHelper.defaultInstance.getPathWithinApplication(request);
        if (mustChangePassword()
                && path.startsWith("/api/")
                && !ALLOWED.contains(request.getMethod() + " " + path)) {
            // Same problem+json as every other error (GlobalExceptionHandler)
            resolver.resolveException(
                    request,
                    response,
                    null,
                    new ApiException(
                            ErrorCode.PASSWORD_CHANGE_REQUIRED,
                            "Choose a new password to continue."));
            return;
        }
        chain.doFilter(request, response);
    }

    private static boolean mustChangePassword() {
        Authentication auth =
                SecurityContextHolder.getContextHolderStrategy().getContext().getAuthentication();
        return auth != null
                && auth.getPrincipal() instanceof SignedInUser user
                && user.mustChangePassword();
    }
}
