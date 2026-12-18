package dev.hossam.reporthub.shared.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * "Signed in but not allowed" → 403 ACCESS_DENIED. A failed CSRF check also arrives here (as a
 * CsrfException, a kind of AccessDeniedException) and becomes 403 CSRF_INVALID.
 */
@Component
class ProblemAccessDeniedHandler implements AccessDeniedHandler {

    private final HandlerExceptionResolver resolver;

    ProblemAccessDeniedHandler(
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver) {
        this.resolver = resolver;
    }

    @Override
    public void handle(
            HttpServletRequest request,
            HttpServletResponse response,
            AccessDeniedException accessDeniedException) {
        resolver.resolveException(request, response, null, accessDeniedException);
    }
}
