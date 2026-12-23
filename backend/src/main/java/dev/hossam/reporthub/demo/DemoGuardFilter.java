package dev.hossam.reporthub.demo;

import dev.hossam.reporthub.shared.error.ApiException;
import dev.hossam.reporthub.shared.error.ErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Profile;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * NFR-06 / threat model "Demo-specific rules": on the public demo nobody changes a password, edits
 * a user or creates an admin, so one visitor can't lock the others out. 403 {@code
 * DEMO_RESTRICTED}. Only in the demo profile (local development keeps every feature); runs after
 * the body size limit, so reading a {@code POST /api/users} body here is bounded.
 */
@Component
@Profile("demo")
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
class DemoGuardFilter extends OncePerRequestFilter {

    private static final Pattern RESET = Pattern.compile("/api/users/[^/]+/reset-password/?");
    private static final Pattern USER = Pattern.compile("/api/users/[^/]+/?");

    private final HandlerExceptionResolver resolver;
    private final JsonMapper json;

    DemoGuardFilter(
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver,
            JsonMapper json) {
        this.resolver = resolver;
        this.json = json;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String method = request.getMethod();
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if ((method.equals("PUT") && path.matches("/api/me/password/?"))
                || (method.equals("POST") && RESET.matcher(path).matches())
                || (method.equals("PUT") && USER.matcher(path).matches())) {
            refuse(request, response);
            return;
        }
        if (method.equals("POST") && path.matches("/api/users/?")) {
            byte[] body = request.getInputStream().readAllBytes();
            if (createsAdmin(body)) {
                refuse(request, response);
                return;
            }
            chain.doFilter(new Replayed(request, body), response);
            return;
        }
        chain.doFilter(request, response);
    }

    private boolean createsAdmin(byte[] body) {
        try {
            JsonNode role = json.readTree(body).path("role");
            return role.isString() && role.asString().strip().equalsIgnoreCase("ADMIN");
        } catch (RuntimeException e) {
            return false; // not JSON: the endpoint itself answers 400
        }
    }

    private void refuse(HttpServletRequest request, HttpServletResponse response) {
        resolver.resolveException(
                request,
                response,
                null,
                new ApiException(ErrorCode.DEMO_RESTRICTED, "Not available in the demo."));
    }

    /** The body read above, given to the endpoint again. */
    private static final class Replayed extends HttpServletRequestWrapper {
        private final byte[] body;

        Replayed(HttpServletRequest request, byte[] body) {
            super(request);
            this.body = body;
        }

        @Override
        public ServletInputStream getInputStream() {
            ByteArrayInputStream in = new ByteArrayInputStream(body);
            return new ServletInputStream() {
                @Override
                public int read() {
                    return in.read();
                }

                @Override
                public int read(byte[] b, int off, int len) {
                    return in.read(b, off, len);
                }

                @Override
                public boolean isFinished() {
                    return in.available() == 0;
                }

                @Override
                public boolean isReady() {
                    return true;
                }

                @Override
                public void setReadListener(ReadListener listener) {
                    throw new UnsupportedOperationException("blocking only");
                }
            };
        }
    }
}
