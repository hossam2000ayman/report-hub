package dev.hossam.reporthub.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** US-01: emails are stored trimmed and lower-case, so sign-in is not case-sensitive. */
class EmailAddressTest {

    @Test
    void US01_emailIsTrimmedAndLowerCased() {
        assertThat(EmailAddress.of("  Sara@ACME.test ").value()).isEqualTo("sara@acme.test");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {"", "   ", "sara", "sara@", "@acme.test", "sara@acme", "sa ra@acme.test"})
    void US01_invalidEmailRejected(String raw) {
        assertThatThrownBy(() -> EmailAddress.of(raw)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void US01_nullEmailRejected() {
        assertThatThrownBy(() -> EmailAddress.of(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void US01_emailOver254CharsRejected() {
        String local = "a".repeat(64);
        String domain = "b".repeat(185) + ".test"; // 64 + 1 + 190 = 255 characters
        assertThatThrownBy(() -> EmailAddress.of(local + "@" + domain))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void US01_emailOf254CharsAccepted() {
        String local = "a".repeat(64);
        String domain = "b".repeat(184) + ".test"; // 254 characters
        assertThat(EmailAddress.of(local + "@" + domain).value()).hasSize(254);
    }
}
