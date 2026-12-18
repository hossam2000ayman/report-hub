package dev.hossam.reporthub.identity.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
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
 * anyone lock any user out. In memory on purpose (spec: resets on restart, no new dependency, one
 * app instance). Memory is bounded in two separate maps (P-11):
 *
 * <ul>
 *   <li><b>failures</b>: recent failures per pair, at most {@code maxKeys}; the least recently used
 *       pair is dropped first, so random emails can't fill the memory.
 *   <li><b>blocks</b>: blocked pairs, at most {@code maxKeys}. Kept apart so a flood of other pairs
 *       can't push a block out early (security review). When full, expired blocks go first, then
 *       the one ending soonest. Each block costs an attacker five BCrypt checks.
 * </ul>
 */
@Component
public class LoginAttemptLimiter {

    static final int MAX_FAILURES = 5;
    static final Duration WINDOW = Duration.ofMinutes(15);
    static final Duration BLOCK = Duration.ofMinutes(15);
    static final int MAX_KEYS = 10_000;

    private final Clock clock;
    private final int maxKeys;
    private final Map<String, Deque<Instant>> failures;
    private final Map<String, Instant> blocks = new HashMap<>();

    @Autowired // two constructors: tell Spring which one to use
    public LoginAttemptLimiter(Clock clock) {
        this(clock, MAX_KEYS);
    }

    /** Tests pass a small {@code maxKeys} to check the caps without 10,000 entries. */
    LoginAttemptLimiter(Clock clock, int maxKeys) {
        this.clock = clock;
        this.maxKeys = maxKeys;
        // accessOrder = true: every read or write moves the pair to the end, the oldest is dropped.
        this.failures =
                new LinkedHashMap<>(16, 0.75f, true) {
                    @Override
                    protected boolean removeEldestEntry(Map.Entry<String, Deque<Instant>> eldest) {
                        return size() > maxKeys;
                    }
                };
    }

    /**
     * Call once per sign-in, <em>before</em> checking the password (but after cheap rejections that
     * can never succeed). Empty = go ahead; the attempt is already counted as a failure, and {@link
     * #recordSuccess} clears it if the password is right. Present = blocked for that long.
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

    /** How long this pair is still blocked, or empty if it may try to sign in. */
    public synchronized Optional<Duration> blockedFor(String email, String ip) {
        String key = key(email, ip);
        Instant until = blocks.get(key);
        Instant now = clock.instant();
        if (until == null) {
            return Optional.empty();
        }
        if (!now.isBefore(until)) {
            blocks.remove(key); // the block is over: counting starts again
            return Optional.empty();
        }
        return Optional.of(Duration.between(now, until));
    }

    synchronized void recordFailure(String email, String ip) {
        String key = key(email, ip);
        Instant now = clock.instant();
        Deque<Instant> recent = failures.computeIfAbsent(key, k -> new ArrayDeque<>());
        Instant windowStart = now.minus(WINDOW);
        while (!recent.isEmpty() && !recent.peekFirst().isAfter(windowStart)) {
            recent.removeFirst(); // older than 15 minutes: no longer counts
        }
        recent.addLast(now);
        if (recent.size() >= MAX_FAILURES) {
            failures.remove(key);
            block(key, now.plus(BLOCK), now);
        }
    }

    /** A successful sign-in forgets earlier failures of this pair (and a block its own try set). */
    public synchronized void recordSuccess(String email, String ip) {
        String key = key(email, ip);
        failures.remove(key);
        blocks.remove(key);
    }

    synchronized int trackedPairs() {
        return failures.size();
    }

    synchronized int blockedPairs() {
        return blocks.size();
    }

    private void block(String key, Instant until, Instant now) {
        if (blocks.size() >= maxKeys && !blocks.containsKey(key)) {
            blocks.values().removeIf(end -> !now.isBefore(end)); // expired first
            if (blocks.size() >= maxKeys) {
                blocks.entrySet().stream()
                        .min(Comparator.comparing(Map.Entry::getValue))
                        .map(Map.Entry::getKey)
                        .ifPresent(blocks::remove); // then the one ending soonest
            }
        }
        blocks.put(key, until);
    }

    /** Same email rule as sign-in (EmailAddress): trimmed and lower-cased. */
    private static String key(String email, String ip) {
        return email.strip().toLowerCase(Locale.ROOT) + '|' + ip;
    }
}
