package dev.hossam.reporthub.shared.security;

import java.time.Duration;
import java.time.Instant;

/**
 * US-02 + D-4: a session lasts the working day, 8 hours from sign-in, however active the user is.
 */
public final class SessionAge {

    public static final Duration MAX = Duration.ofHours(8);

    private SessionAge() {}

    public static boolean isExpired(Instant signedInAt, Instant now) {
        return !now.isBefore(signedInAt.plus(MAX));
    }
}
