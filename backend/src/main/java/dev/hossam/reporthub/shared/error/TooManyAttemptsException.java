package dev.hossam.reporthub.shared.error;

import java.time.Duration;

/**
 * 429 {@code TOO_MANY_ATTEMPTS}. {@link GlobalExceptionHandler} adds the {@code Retry-After} header
 * in whole seconds (api-conventions), so the client knows when to try again.
 */
public class TooManyAttemptsException extends ApiException {

    private final Duration retryAfter;

    public TooManyAttemptsException(Duration retryAfter) {
        super(ErrorCode.TOO_MANY_ATTEMPTS, "Too many failed sign-ins. Try again later.");
        this.retryAfter = retryAfter;
    }

    /** Whole seconds, rounded up and at least 1, so "try again in 0 seconds" never happens. */
    public long retryAfterSeconds() {
        long seconds = retryAfter.toSeconds() + (retryAfter.toNanosPart() > 0 ? 1 : 0);
        return Math.max(1, seconds);
    }
}
