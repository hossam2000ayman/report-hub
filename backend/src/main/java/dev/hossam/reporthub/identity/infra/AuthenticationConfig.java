package dev.hossam.reporthub.identity.infra;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AccountStatusUserDetailsChecker;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Email + password check with Spring's own provider (threat model: Spoofing). Every answer takes
 * the same time, so nobody can tell accounts apart:
 *
 * <ul>
 *   <li>unknown email: Spring still hashes a dummy password;
 *   <li>deactivated account (BR-14): the password is checked <em>first</em>, the account status
 *       after. Spring's default order is the other way round, which answers a deactivated account
 *       faster.
 * </ul>
 */
@Configuration
class AuthenticationConfig {

    @Bean
    AuthenticationManager authenticationManager(
            UserDetailsService userDetailsService, PasswordEncoder passwordEncoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder);
        provider.setPreAuthenticationChecks(user -> {}); // nothing before the password check
        provider.setPostAuthenticationChecks(new AccountStatusUserDetailsChecker());
        return new ProviderManager(provider);
    }
}
