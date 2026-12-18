package dev.hossam.reporthub.shared.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Until F1.1b: only the health endpoint and the SPA are public, every {@code /api/**} call is
 * denied, and every security error is problem+json (401 NOT_AUTHENTICATED, 403 ACCESS_DENIED or
 * CSRF_INVALID).
 *
 * <p>F1.1b adds session login and the SPA CSRF setup (ADR-003); F1.2 the role matrix. Denying by
 * default means nothing is accidentally open while there is no login yet.
 */
@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            ProblemAuthenticationEntryPoint authenticationEntryPoint,
            ProblemAccessDeniedHandler accessDeniedHandler)
            throws Exception {
        http.authorizeHttpRequests(auth ->
                        auth.requestMatchers("/actuator/health", "/actuator/health/**")
                                .permitAll()
                                .requestMatchers("/api/**")
                                .denyAll()
                                .anyRequest()
                                .permitAll())
                .exceptionHandling(e ->
                        e.authenticationEntryPoint(authenticationEntryPoint)
                                .accessDeniedHandler(accessDeniedHandler));
        return http.build();
    }

    /**
     * No sign-in until F1.1b. Without this bean Spring Boot creates a default "user" account and
     * logs its generated password at startup, which breaks the "never log passwords" rule.
     */
    @Bean
    UserDetailsService noUsersYet() {
        return username -> {
            throw new UsernameNotFoundException("No sign-in until F1.1b");
        };
    }
}
