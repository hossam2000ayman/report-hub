package dev.hossam.reporthub.identity.infra;

import dev.hossam.reporthub.identity.application.SessionUser;
import dev.hossam.reporthub.identity.domain.EmailAddress;
import dev.hossam.reporthub.identity.domain.UserRepository;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

/**
 * How Spring Security finds a user at sign-in: by normalized email (US-01/US-02). An unknown or
 * malformed email is "not found", which Spring reports as bad credentials (no account guessing).
 */
@Service
class UserDetailsServiceAdapter implements UserDetailsService {

    private final UserRepository users;

    UserDetailsServiceAdapter(UserRepository users) {
        this.users = users;
    }

    @Override
    public UserDetails loadUserByUsername(String rawEmail) {
        EmailAddress email;
        try {
            email = EmailAddress.of(rawEmail);
        } catch (IllegalArgumentException e) {
            throw new UsernameNotFoundException("no such user");
        }
        return users.findByEmail(email)
                .map(SessionUser::from)
                .orElseThrow(() -> new UsernameNotFoundException("no such user"));
    }
}
