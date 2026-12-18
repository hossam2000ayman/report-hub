package dev.hossam.reporthub.identity.infra;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * BR-14 + threat model (Spoofing): the password is checked before the account status, so a
 * deactivated account takes as long to answer as an active one and can't be told apart by timing.
 */
class AuthenticationConfigTest {

    private final PasswordEncoder encoder = new BCryptPasswordEncoder(4); // fast for tests
    private final AuthenticationManager manager =
            new AuthenticationConfig()
                    .authenticationManager(
                            email ->
                                    User.withUsername(email)
                                            .password(encoder.encode("correct-horse-1"))
                                            .disabled(true)
                                            .build(),
                            encoder);

    @Test
    void BR14_deactivatedUserWithWrongPasswordFailsOnThePassword() {
        assertThatThrownBy(() -> manager.authenticate(token("wrong-password-1")))
                .isInstanceOf(BadCredentialsException.class);
    }

    @Test
    void BR14_deactivatedUserWithRightPasswordIsStillRefused() {
        assertThatThrownBy(() -> manager.authenticate(token("correct-horse-1")))
                .isInstanceOf(DisabledException.class);
    }

    private static UsernamePasswordAuthenticationToken token(String password) {
        return UsernamePasswordAuthenticationToken.unauthenticated("omar@acme.test", password);
    }
}
