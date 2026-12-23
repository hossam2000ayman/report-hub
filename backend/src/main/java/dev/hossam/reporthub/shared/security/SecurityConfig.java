package dev.hossam.reporthub.shared.security;

import java.time.Clock;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Session sign-in with CSRF protection for the SPA (ADR-003). Every security error is problem+json
 * (401 NOT_AUTHENTICATED, 403 ACCESS_DENIED or CSRF_INVALID).
 *
 * <p>Two layers (decision P-8): the URL rules below only require a signed-in user for {@code
 * /api/**}; each endpoint method then says which roles may call it with {@code @PreAuthorize} (see
 * {@link Roles}). {@code RoleRulesTests} fails the build if an {@code /api} endpoint has no such
 * rule, which keeps "deny by default" true as the app grows.
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            CsrfTokenRepository csrfTokenRepository,
            Clock clock,
            ProblemAuthenticationEntryPoint authenticationEntryPoint,
            ProblemAccessDeniedHandler accessDeniedHandler,
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptionResolver)
            throws Exception {
        http.authorizeHttpRequests(
                        auth -> {
                            // Admin-only endpoints answer 403 before the body is read
                            // (AdminEndpoints).
                            AdminEndpoints.ALL.forEach(endpoint ->
                                    auth.requestMatchers(
                                                    AdminEndpoints.method(endpoint),
                                                    AdminEndpoints.pattern(endpoint))
                                            .hasRole(Roles.ADMIN));
                            // Uploads: refused for VIEWERs before Tomcat hands the 10 MB body to
                            // the
                            // app (spec F4 §3 order: role before file).
                            auth.requestMatchers(HttpMethod.POST, "/api/uploads")
                                    .hasAnyRole(Roles.UPLOADER, Roles.ADMIN);
                            auth.requestMatchers("/actuator/health", "/actuator/health/**")
                                    .permitAll()
                                    .requestMatchers(HttpMethod.POST, "/api/auth/login")
                                    .permitAll()
                                    // the demo sign-in banner (H3); the endpoint exists only in
                                    // the local and demo profiles, elsewhere this is a 404
                                    .requestMatchers(HttpMethod.GET, "/api/demo")
                                    .permitAll()
                                    // Who exactly: @PreAuthorize on each endpoint (P-8), enforced
                                    // by RoleRulesTests. Here only "signed in".
                                    .requestMatchers("/api/**")
                                    .authenticated()
                                    .anyRequest()
                                    .permitAll();
                        })
                // SPA setup from the Spring Security 7 docs; same repository as the sign-in
                // endpoint, which issues a new token after sign-in.
                .csrf(csrf -> csrf.spa().csrfTokenRepository(csrfTokenRepository))
                // Sign-out: POST only, needs the CSRF token, deletes the session row; 204 even
                // without a session (idempotent).
                .logout(logout ->
                        logout.logoutUrl("/api/auth/logout")
                                .logoutSuccessHandler(
                                        new HttpStatusReturningLogoutSuccessHandler(
                                                HttpStatus.NO_CONTENT)))
                // No "save the request, redirect after login": that's for HTML login pages, and it
                // would create a session row for every anonymous 401 (bots included).
                .requestCache(cache -> cache.disable())
                // The working-day limit: 8 h after sign-in, checked once the session is loaded.
                .addFilterAfter(
                        new AbsoluteSessionTimeoutFilter(clock), SecurityContextHolderFilter.class)
                // Temporary password: only "who am I", "change it" and "sign out" (spec F1 §3).
                // After the authorization step, so anonymous calls still get 401 first.
                .addFilterAfter(
                        new PasswordChangeRequiredFilter(exceptionResolver),
                        AuthorizationFilter.class)
                .exceptionHandling(e ->
                        e.authenticationEntryPoint(authenticationEntryPoint)
                                .accessDeniedHandler(accessDeniedHandler));
        return http.build();
    }

    /** {@code XSRF-TOKEN} cookie that the SPA's JavaScript reads and sends back as a header. */
    @Bean
    CsrfTokenRepository csrfTokenRepository() {
        return CookieCsrfTokenRepository.withHttpOnlyFalse();
    }
}
