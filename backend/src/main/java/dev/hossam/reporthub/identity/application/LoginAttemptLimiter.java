package dev.hossam.reporthub.identity.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Spec F1 §3 "Login rate limit" (threat model: password guessing). Five failed sign-ins for the
 * same email from the same client IP within 15 minutes block that pair for 15 minutes, even with
 * the right password.
 *
 * <p>Why the pair: per IP alone would block a whole office behind one IP; per email alone would let
 * anyone lock any user out. In memory on purpose (spec: resets on restart, no new dependency); at
 * most {@code maxKeys} pairs are kept and the least recently used one is dropped first (P-11), so
 * random emails can't fill the memory.
 *
 * <p>Known limit, accepted for 1.0: someone who sends 10,000 other pairs could push a blocked pair
 * out early. Each of those requests runs BCrypt, so that costs them far more than it gains.
 */
@Component
public class LoginAttemptLimiter {

    static final int MAX_FAILURES = 5;
    static final Duration WINDOW = Duration.ofMinutes(15);
    static final Duration BLOCK = Duration.ofMinutes(15);
    static final int MAX_KEYS = 10_000;

    private final Clock clock;
    private final Map<String, Attempts> byKey;

    @Autowired // two constructors: tell Spring which one to use
    public LoginAttemptLimiter(Clock clock) {
        this(clock, MAX_KEYS);
    }

    /** Tests pass a small {@code maxKeys} to check the cap without 10,000 entries. */
    LoginAttemptLimiter(Clock clock, int maxKeys) {
        this.clock = clock;
        // accessOrder = true: every read or write moves the pair to the end, the oldest is dropped.
        this.byKey =
                new LinkedHashMap<>(16, 0.75f, true) {
                    @Override
                    protected boolean removeEldestEntry(Map.Entry<String, Attempts> eldest) {
                        return size() > maxKeys;
                    }
                };
    }

    /** How long this pair is still blocked, or empty if it may try to sign in. */
    public synchronized Optional<Duration> blockedFor(String email, String ip) {
        Attempts attempts = byKey.get(key(email, ip));
        Instant now = clock.instant();
        if (attempts == null || attempts.blockedUntil == null) {
            return Optional.empty();
        }
        if (!now.isBefore(attempts.blockedUntil)) {
            return Optional.empty();
        }
        return Optional.of(Duration.between(now, attempts.blockedUntil));
    }

    /**
     * Call once per sign-in, <em>before</em> checking the password. Empty = go ahead; the attempt
     * is already counted as a failure, and {@link #recordSuccess} clears it if the password is
     * right. Present = blocked for that long.
     *
     * <p>Check and count are one atomic step on purpose: if the failure were counted only after
     * BCrypt answered, 100 parallel requests would all pass the check first (100 guesses, not 5).
     */
    public synchronized Optional<Duration> tryAttempt(String email, String ip) {
        Optional<Duration> blocked = blockedFor(email, ip);
        if (blocked.isEmpty()) {
            recordFailure(email, ip);
        }
        return blocked;
    }

    synchronized void recordFailure(String email, String ip) {
        Instant now = clock.instant();
        Attempts attempts = byKey.computeIfAbsent(key(email, ip), k -> new Attempts());
        if (attempts.blockedUntil != null && !now.isBefore(attempts.blockedUntil)) {
            attempts.blockedUntil = null; // the block is over: counting starts again
        }
        Instant windowStart = now.minus(WINDOW);
        while (!attempts.failures.isEmpty()
                && !attempts.failures.peekFirst().isAfter(windowStart)) {
            attempts.failures.removeFirst(); // older than 15 minutes: no longer counts
        }
        attempts.failures.addLast(now);
        if (attempts.failures.size() >= MAX_FAILURES) {
            attempts.blockedUntil = now.plus(BLOCK);
            attempts.failures.clear();
        }
    }

    /** A successful sign-in forgets earlier failures of this pair. */
    public synchronized void recordSuccess(String email, String ip) {
        byKey.remove(key(email, ip));
    }

    synchronized int size() {
        return byKey.size();
    }

    /** Same email rule as sign-in (EmailAddress): trimmed and lower-cased. */
    private static String key(String email, String ip) {
        return email.strip().toLowerCase(Locale.ROOT) + '|' + ip;
    }

    private static final class Attempts {
        private final Deque<Instant> failures = new ArrayDeque<>();
        private Instant blockedUntil;
    }
}
