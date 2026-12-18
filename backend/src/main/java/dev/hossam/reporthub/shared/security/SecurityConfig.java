package dev.hossam.reporthub.shared.security;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRepository;

/**
 * Session sign-in with CSRF protection for the SPA (ADR-003). Every security error is problem+json
 * (401 NOT_AUTHENTICATED, 403 ACCESS_DENIED or CSRF_INVALID).
 *
 * <p>Deny by default: an {@code /api} path not listed here is refused until its feature adds a rule
 * (the role matrix arrives in F1.2).
 */
@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            CsrfTokenRepository csrfTokenRepository,
            Clock clock,
            ProblemAuthenticationEntryPoint authenticationEntryPoint,
            ProblemAccessDeniedHandler accessDeniedHandler)
            throws Exception {
        http.authorizeHttpRequests(auth ->
                        auth.requestMatchers("/actuator/health", "/actuator/health/**")
                                .permitAll()
                                .requestMatchers(HttpMethod.POST, "/api/auth/login")
                                .permitAll()
                                .requestMatchers(HttpMethod.GET, "/api/me")
                                .authenticated()
                                .requestMatchers("/api/**")
                                .denyAll()
                                .anyRequest()
                                .permitAll())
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
