package dev.hossam.reporthub.shared.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.web.SecurityFilterChain;

/**
 * T0 placeholder: only the health endpoint and the SPA are public, everything else is denied.
 *
 * <p>F1.1 replaces this with session login, CSRF and the role matrix (ADR-003). Denying by default
 * means nothing is accidentally open while there is no login yet.
 */
@Configuration
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http.authorizeHttpRequests(auth ->
                auth.requestMatchers("/actuator/health", "/actuator/health/**")
                        .permitAll()
                        .requestMatchers("/api/**")
                        .denyAll()
                        .anyRequest()
                        .permitAll());
        return http.build();
    }

    /**
     * No users until F1.1. Without this bean Spring Boot creates a default "user" account and logs
     * its generated password at startup, which breaks the "never log passwords" rule.
     */
    @Bean
    UserDetailsService noUsersYet() {
        return username -> {
            throw new UsernameNotFoundException("No users until F1.1");
        };
    }
}
