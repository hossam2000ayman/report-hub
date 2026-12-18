package dev.hossam.reporthub.shared.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Ends a signed-in session 8 hours after sign-in (D-4). Runs right after Spring Security loads the
 * session: an expired session is deleted and the request continues as anonymous, so protected paths
 * answer 401 NOT_AUTHENTICATED.
 *
 * <p>A signed-in session without a sign-in time can only come from a bug or tampering, so it is
 * treated as expired too. Not a Spring bean on purpose: Boot would also register it as a second,
 * plain servlet filter.
 */
class AbsoluteSessionTimeoutFilter extends OncePerRequestFilter {

    private final Clock clock;

    AbsoluteSessionTimeoutFilter(Clock clock) {
        this.clock = clock;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        HttpSession session = request.getSession(false);
        if (session != null && isSignedIn(session) && isTooOld(session)) {
            session.invalidate(); // Spring Session deletes the row
            SecurityContextHolder.getContextHolderStrategy().clearContext();
        }
        chain.doFilter(request, response);
    }

    private static boolean isSignedIn(HttpSession session) {
        return session.getAttribute(
                        HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY)
                != null;
    }

    private boolean isTooOld(HttpSession session) {
        Object signedInAt = session.getAttribute(SessionAttributes.SIGNED_IN_AT);
        return !(signedInAt instanceof Instant at) || SessionAge.isExpired(at, clock.instant());
    }
}
