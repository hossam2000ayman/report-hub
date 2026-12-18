package dev.hossam.reporthub.shared.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/** US-02 + D-4: a session ends 8 hours after sign-in, whatever the user does. */
class SessionAgeTest {

    private static final Instant SIGNED_IN = Instant.parse("2026-12-18T08:00:00Z");

    @Test
    void US02_sessionYoungerThan8hIsValid() {
        Instant at1559 = SIGNED_IN.plus(Duration.ofHours(7).plusMinutes(59));

        assertThat(SessionAge.isExpired(SIGNED_IN, at1559)).isFalse();
    }

    @Test
    void US02_sessionOlderThan8hIsExpired() {
        Instant at1600 = SIGNED_IN.plus(Duration.ofHours(8));
        Instant at1601 = SIGNED_IN.plus(Duration.ofHours(8).plusMinutes(1));

        assertThat(SessionAge.isExpired(SIGNED_IN, at1600)).isTrue();
        assertThat(SessionAge.isExpired(SIGNED_IN, at1601)).isTrue();
    }
}
