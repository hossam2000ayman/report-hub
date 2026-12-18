package dev.hossam.reporthub.shared.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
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
