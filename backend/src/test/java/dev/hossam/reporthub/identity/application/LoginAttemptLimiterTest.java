package dev.hossam.reporthub.identity.application;

import static org.assertj.core.api.Assertions.assertThat;

import dev.hossam.reporthub.MutableClock;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

/** Spec F1 §3 "Login rate limit": 5 failures per (email, IP) in 15 minutes → blocked 15 minutes. */
class LoginAttemptLimiterTest {

    private static final String IP = "203.0.113.9";

    private final MutableClock clock = new MutableClock(Instant.parse("2026-12-18T08:00:00Z"));
    private final LoginAttemptLimiter limiter = new LoginAttemptLimiter(clock);

    private void fail(int times, String email) {
        for (int i = 0; i < times; i++) {
            limiter.recordFailure(email, IP);
        }
    }

    @Test
    void TOO_MANY_ATTEMPTS_fourFailuresAreStillAllowed() {
        fail(4, "sara@acme.test");

        assertThat(limiter.blockedFor("sara@acme.test", IP)).isEmpty();
    }

    @Test
    void TOO_MANY_ATTEMPTS_fifthFailureBlocksFor15Minutes() {
        fail(5, "sara@acme.test");

        assertThat(limiter.blockedFor("sara@acme.test", IP)).contains(Duration.ofMinutes(15));
    }

    @Test
    void TOO_MANY_ATTEMPTS_remainingTimeCountsDownThenUnblocks() {
        fail(5, "sara@acme.test");

        clock.advance(Duration.ofMinutes(10));
        assertThat(limiter.blockedFor("sara@acme.test", IP)).contains(Duration.ofMinutes(5));

        clock.advance(Duration.ofMinutes(5));
        assertThat(limiter.blockedFor("sara@acme.test", IP)).isEmpty();
    }

    @Test
    void TOO_MANY_ATTEMPTS_afterTheBlockTheCountStartsAgain() {
        fail(5, "sara@acme.test");
        clock.advance(Duration.ofMinutes(15));

        fail(4, "sara@acme.test");

        assertThat(limiter.blockedFor("sara@acme.test", IP)).isEmpty();
    }

    @Test
    void TOO_MANY_ATTEMPTS_successClearsTheFailures() {
        fail(4, "sara@acme.test");

        limiter.recordSuccess("sara@acme.test", IP);
        fail(4, "sara@acme.test");

        assertThat(limiter.blockedFor("sara@acme.test", IP)).isEmpty();
    }

    /** The window slides: failures older than 15 minutes no longer count. */
    @Test
    void TOO_MANY_ATTEMPTS_oldFailuresLeaveTheWindow() {
        fail(4, "sara@acme.test");
        clock.advance(Duration.ofMinutes(15).plusSeconds(1));

        fail(1, "sara@acme.test");

        assertThat(limiter.blockedFor("sara@acme.test", IP)).isEmpty();
    }

    @Test
    void TOO_MANY_ATTEMPTS_keyIsEmailAndIpTogether() {
        fail(5, "sara@acme.test");

        assertThat(limiter.blockedFor("omar@acme.test", IP)).isEmpty(); // other email, same IP
        assertThat(limiter.blockedFor("sara@acme.test", "198.51.100.7")).isEmpty(); // other IP
    }

    /** Same rules as sign-in (EmailAddress): " Sara@ACME.test " is the same account. */
    @Test
    void TOO_MANY_ATTEMPTS_emailIsTrimmedAndLowerCased() {
        fail(3, "sara@acme.test");
        fail(2, " Sara@ACME.test ");

        assertThat(limiter.blockedFor("SARA@acme.test", IP)).isPresent();
    }

    /**
     * Self-review fix: parallel requests don't wait for BCrypt's answer, so each attempt must count
     * the moment it starts. Five attempts still "in flight" already block the sixth.
     */
    @Test
    void TOO_MANY_ATTEMPTS_attemptsCountBeforeThePasswordIsChecked() {
        for (int i = 0; i < 5; i++) {
            assertThat(limiter.tryAttempt("sara@acme.test", IP)).isEmpty(); // allowed, counted
        }

        assertThat(limiter.tryAttempt("sara@acme.test", IP)).contains(Duration.ofMinutes(15));
    }

    @Test
    void TOO_MANY_ATTEMPTS_rightPasswordAfterTryAttemptClearsTheCount() {
        for (int i = 0; i < 4; i++) {
            limiter.tryAttempt("sara@acme.test", IP);
        }

        limiter.tryAttempt("sara@acme.test", IP); // 5th: counted, which blocks...
        limiter.recordSuccess("sara@acme.test", IP); // ...but the password was right

        assertThat(limiter.blockedFor("sara@acme.test", IP)).isEmpty();
    }

    /** P-11: random emails can't fill the memory; the least recently used pair is dropped. */
    @Test
    void TOO_MANY_ATTEMPTS_tracksAtMostMaxKeys() {
        LoginAttemptLimiter small = new LoginAttemptLimiter(clock, 3);
        small.recordFailure("sara@acme.test", IP);
        small.recordFailure("sara@acme.test", IP); // sara: 2 failures, oldest pair

        small.recordFailure("a@acme.test", IP);
        small.recordFailure("b@acme.test", IP);
        small.recordFailure("c@acme.test", IP); // 4th pair → sara's failures are dropped

        assertThat(small.trackedPairs()).isEqualTo(3);
        for (int i = 0; i < 4; i++) {
            small.recordFailure("sara@acme.test", IP); // counting starts from 0 again
        }
        assertThat(small.blockedFor("sara@acme.test", IP)).isEmpty();
    }

    /** Security review: a flood of other pairs must not push an active block out of memory. */
    @Test
    void TOO_MANY_ATTEMPTS_floodOfOtherPairsDoesNotEndABlock() {
        LoginAttemptLimiter small = new LoginAttemptLimiter(clock, 3);
        fail(5, small, "sara@acme.test"); // blocked

        for (int i = 0; i < 100; i++) {
            small.recordFailure("random-" + i + "@acme.test", IP);
        }

        assertThat(small.blockedFor("sara@acme.test", IP)).isPresent();
    }

    /** Blocks are capped too: expired ones go first, then the one ending soonest. */
    @Test
    void TOO_MANY_ATTEMPTS_blocksAreCappedOldestEndingFirst() {
        LoginAttemptLimiter small = new LoginAttemptLimiter(clock, 2);
        fail(5, small, "a@acme.test");
        clock.advance(Duration.ofMinutes(1));
        fail(5, small, "b@acme.test");
        clock.advance(Duration.ofMinutes(1));

        fail(5, small, "c@acme.test"); // third block: a (ending soonest) is dropped

        assertThat(small.blockedPairs()).isEqualTo(2);
        assertThat(small.blockedFor("a@acme.test", IP)).isEmpty();
        assertThat(small.blockedFor("b@acme.test", IP)).isPresent();
        assertThat(small.blockedFor("c@acme.test", IP)).isPresent();
    }

    /**
     * Security review: one IP that collects many blocks is stuffing credentials (and could fill the
     * block map). After 20 active blocks, every new pair from that IP is refused too.
     */
    @Test
    void TOO_MANY_ATTEMPTS_ipWithManyBlocksIsBlockedForEveryEmail() {
        for (int i = 0; i < LoginAttemptLimiter.MAX_BLOCKS_PER_IP; i++) {
            fail(5, "victim-" + i + "@acme.test");
        }

        assertThat(limiter.tryAttempt("someone-new@acme.test", IP)).isPresent();
        assertThat(limiter.tryAttempt("someone-new@acme.test", "198.51.100.7")).isEmpty();
    }

    /**
     * Security review: a shared office IP must not lock out its own people. A pair that signed in
     * successfully from this IP before skips the IP cap (its own pair limit still applies).
     */
    @Test
    void TOO_MANY_ATTEMPTS_knownPairSkipsTheIpCap() {
        limiter.tryAttempt("sara@acme.test", IP);
        limiter.recordSuccess("sara@acme.test", IP); // sara signed in from here before
        for (int i = 0; i < LoginAttemptLimiter.MAX_BLOCKS_PER_IP; i++) {
            fail(5, "victim-" + i + "@acme.test");
        }

        assertThat(limiter.tryAttempt("sara@acme.test", IP)).isEmpty();
        assertThat(limiter.tryAttempt("someone-new@acme.test", IP)).isPresent();
    }

    @Test
    void TOO_MANY_ATTEMPTS_knownPairIsForgottenAfter30Days() {
        limiter.tryAttempt("sara@acme.test", IP);
        limiter.recordSuccess("sara@acme.test", IP);
        clock.advance(LoginAttemptLimiter.KNOWN_PAIR_TTL.plusSeconds(1));
        for (int i = 0; i < LoginAttemptLimiter.MAX_BLOCKS_PER_IP; i++) {
            fail(5, "victim-" + i + "@acme.test");
        }

        assertThat(limiter.tryAttempt("sara@acme.test", IP)).isPresent();
    }

    @Test
    void TOO_MANY_ATTEMPTS_ipBlockEndsWhenItsBlocksExpire() {
        for (int i = 0; i < LoginAttemptLimiter.MAX_BLOCKS_PER_IP; i++) {
            fail(5, "victim-" + i + "@acme.test");
        }

        clock.advance(LoginAttemptLimiter.BLOCK);

        assertThat(limiter.tryAttempt("someone-new@acme.test", IP)).isEmpty();
    }

    private static void fail(int times, LoginAttemptLimiter target, String email) {
        for (int i = 0; i < times; i++) {
            target.recordFailure(email, IP);
        }
    }
}
