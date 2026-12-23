package dev.hossam.reporthub.identity.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Spec F1 §3 "Login rate limit" (threat model: password guessing). Five failed sign-ins for the
 * same email from the same client IP within 15 minutes block that pair for 15 minutes, even with
 * the right password.
 *
 * <p>Why the pair: per IP alone would block a whole office behind one IP; per email alone would let
 * anyone lock any user out. In memory on purpose (spec: resets on restart, no new dependency, one
 * app instance). Every map is bounded (P-11):
 *
 * <ul>
 *   <li><b>failures</b>: recent failures per pair, at most {@code maxKeys}, least recently used
 *       dropped first, so random emails can't fill the memory.
 *   <li><b>blocks</b>: blocked pairs, at most {@code maxKeys}, kept apart so a flood of other pairs
 *       can't push a block out early. Indexed by IP, so per-IP checks never scan the whole map.
 *   <li><b>known pairs</b>: pairs that signed in successfully, remembered {@link #KNOWN_PAIR_TTL}.
 * </ul>
 *
 * <p>Credential stuffing: an IP holding {@link #MAX_BLOCKS_PER_IP} active blocks gets no new pairs
 * until its blocks expire, so filling the block map needs hundreds of IPs and thousands of BCrypt
 * checks. Known pairs skip this IP cap, so a shared office IP can't lock out its own people (their
 * own pair limit still applies). Beyond this (CAPTCHA, a store shared by several instances) is
 * hardening for later (H1), named in the threat model.
 */
@Component
public class LoginAttemptLimiter {

    static final int MAX_FAILURES = 5;
    static final Duration WINDOW = Duration.ofMinutes(15);
    static final Duration BLOCK = Duration.ofMinutes(15);
    static final int MAX_KEYS = 10_000;
    static final int MAX_BLOCKS_PER_IP = 20;
    static final Duration KNOWN_PAIR_TTL = Duration.ofDays(30);

    private final Clock clock;
    private final int maxKeys;
    private final Map<String, Deque<Instant>> failures;
    private final Map<String, Instant> knownPairs;
    private final Map<String, Block> blocks = new HashMap<>();
    private final Map<String, Set<String>> blockedKeysByIp = new HashMap<>();

    private record Block(String ip, Instant until) {}

    @Autowired // two constructors: tell Spring which one to use
    public LoginAttemptLimiter(Clock clock) {
        this(clock, MAX_KEYS);
    }

    /** Tests pass a small {@code maxKeys} to check the caps without 10,000 entries. */
    LoginAttemptLimiter(Clock clock, int maxKeys) {
        this.clock = clock;
        this.maxKeys = maxKeys;
        this.failures = lruMap(maxKeys);
        this.knownPairs = lruMap(maxKeys);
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
        String key = key(email, ip);
        Optional<Duration> blocked = blockedFor(key).or(() -> ipBlockedFor(key, ip));
        if (blocked.isEmpty()) {
            countFailure(key, ip);
        }
        return blocked;
    }

    /** How long this pair is still blocked, or empty if it may try to sign in. */
    public synchronized Optional<Duration> blockedFor(String email, String ip) {
        return blockedFor(key(email, ip));
    }

    synchronized void recordFailure(String email, String ip) {
        countFailure(key(email, ip), ip);
    }

    /**
     * A successful sign-in forgets earlier failures of this pair (and a block its own try set), and
     * remembers the pair as known.
     */
    public synchronized void recordSuccess(String email, String ip) {
        String key = key(email, ip);
        failures.remove(key);
        unblock(key);
        knownPairs.put(key, clock.instant());
    }

    synchronized int trackedPairs() {
        return failures.size();
    }

    synchronized int blockedPairs() {
        return blocks.size();
    }

    private Optional<Duration> blockedFor(String key) {
        Block block = blocks.get(key);
        Instant now = clock.instant();
        if (block == null) {
            return Optional.empty();
        }
        if (!now.isBefore(block.until())) {
            unblock(key); // the block is over: counting starts again
            return Optional.empty();
        }
        return Optional.of(Duration.between(now, block.until()));
    }

    private void countFailure(String key, String ip) {
        Instant now = clock.instant();
        Deque<Instant> recent = failures.computeIfAbsent(key, k -> new ArrayDeque<>());
        Instant windowStart = now.minus(WINDOW);
        while (!recent.isEmpty() && !recent.peekFirst().isAfter(windowStart)) {
            recent.removeFirst(); // older than 15 minutes: no longer counts
        }
        recent.addLast(now);
        if (recent.size() >= MAX_FAILURES) {
            failures.remove(key);
            block(key, ip, now);
        }
    }

    /**
     * Blocked as a whole while the IP holds too many active pair blocks; known pairs are exempt.
     * Looks only at this IP's own blocks (at most about {@link #MAX_BLOCKS_PER_IP}).
     */
    private Optional<Duration> ipBlockedFor(String key, String ip) {
        Set<String> keys = blockedKeysByIp.get(ip);
        if (keys == null || keys.size() < MAX_BLOCKS_PER_IP || isKnown(key)) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        List.copyOf(keys).forEach(this::blockedFor); // drops this IP's expired blocks
        Set<String> active = blockedKeysByIp.getOrDefault(ip, Set.of());
        if (active.size() < MAX_BLOCKS_PER_IP) {
            return Optional.empty();
        }
        // Until enough of its blocks end to bring it under the cap.
        return active.stream()
                .map(k -> blocks.get(k).until())
                .sorted(Comparator.reverseOrder())
                .skip(MAX_BLOCKS_PER_IP - 1L)
                .findFirst()
                .map(until -> Duration.between(now, until));
    }

    private boolean isKnown(String key) {
        Instant lastSuccess = knownPairs.get(key);
        if (lastSuccess == null) {
            return false;
        }
        if (clock.instant().isAfter(lastSuccess.plus(KNOWN_PAIR_TTL))) {
            knownPairs.remove(key);
            return false;
        }
        return true;
    }

    private void block(String key, String ip, Instant now) {
        unblock(key);
        if (blocks.size() >= maxKeys) {
            // Only when the map is full, which needs hundreds of IPs (per-IP cap) and thousands
            // of BCrypt checks: drop expired blocks, then, as a last resort, the one ending
            // soonest.
            blocks.entrySet().stream()
                    .filter(e -> !now.isBefore(e.getValue().until()))
                    .map(Map.Entry::getKey)
                    .toList()
                    .forEach(this::unblock);
            if (blocks.size() >= maxKeys) {
                blocks.entrySet().stream()
                        .min(Comparator.comparing(e -> e.getValue().until()))
                        .map(Map.Entry::getKey)
                        .ifPresent(this::unblock);
            }
        }
        blocks.put(key, new Block(ip, now.plus(BLOCK)));
        blockedKeysByIp.computeIfAbsent(ip, i -> new HashSet<>()).add(key);
    }

    private void unblock(String key) {
        Block removed = blocks.remove(key);
        if (removed != null) {
            Set<String> keys = blockedKeysByIp.get(removed.ip());
            if (keys != null) {
                keys.remove(key);
                if (keys.isEmpty()) {
                    blockedKeysByIp.remove(removed.ip());
                }
            }
        }
    }

    /**
     * accessOrder = true: every read or write moves the entry to the end, the oldest is dropped.
     */
    private static <V> Map<String, V> lruMap(int maxEntries) {
        return new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, V> eldest) {
                return size() > maxEntries;
            }
        };
    }

    /** Same email rule as sign-in (EmailAddress): trimmed and lower-cased. */
    private static String key(String email, String ip) {
        return email.strip().toLowerCase(Locale.ROOT) + '|' + ip;
    }
}
