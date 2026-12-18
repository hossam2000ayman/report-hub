package dev.hossam.reporthub.identity.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/** NFR-04 + decision D-3: 10 characters minimum, 72 UTF-8 bytes maximum (BCrypt's limit). */
class PasswordPolicyTest {

    @Test
    void NFR04_passwordUnder10CharsRejected() {
        assertThat(PasswordPolicy.check("123456789")).contains(PasswordViolation.TOO_SHORT);
    }

    @Test
    void NFR04_passwordOf10CharsAccepted() {
        assertThat(PasswordPolicy.check("1234567890")).isEmpty();
    }

    @Test
    void NFR04_passwordOver72BytesRejected() {
        String arabic = "ب".repeat(37); // 37 characters, but 74 bytes in UTF-8
        assertThat(arabic.getBytes(StandardCharsets.UTF_8)).hasSize(74);

        assertThat(PasswordPolicy.check(arabic)).contains(PasswordViolation.TOO_LONG);
    }

    @Test
    void NFR04_72ByteAsciiPasswordAccepted() {
        assertThat(PasswordPolicy.check("a".repeat(72))).isEmpty();
    }

    @Test
    void NFR04_73ByteAsciiPasswordRejected() {
        assertThat(PasswordPolicy.check("a".repeat(73))).contains(PasswordViolation.TOO_LONG);
    }

    @Test
    void NFR04_nullPasswordRejected() {
        assertThat(PasswordPolicy.check(null)).contains(PasswordViolation.TOO_SHORT);
    }
}
