package dev.hossam.reporthub.ingestion.application;

import java.time.Duration;

/**
 * A time budget for checking one file, both passes together (threat model: DoS). A crafted file can
 * be small and still cost a lot of CPU (e.g. every cell pointing at a long shared text); after the
 * budget the check stops, so a gate permit is never held for long. A valid 10 MB file needs ~5 s.
 */
final class CheckDeadline {

    private final long deadlineNanos;

    private CheckDeadline(long deadlineNanos) {
        this.deadlineNanos = deadlineNanos;
    }

    static CheckDeadline in(Duration budget) {
        return new CheckDeadline(System.nanoTime() + budget.toNanos());
    }

    /**
     * @throws Exceeded when the budget is used up
     */
    void check() {
        if (System.nanoTime() - deadlineNanos > 0) {
            throw new Exceeded();
        }
    }

    /** Unchecked, so it passes through the readers' row callbacks. */
    static final class Exceeded extends RuntimeException {
        Exceeded() {
            super("check time limit exceeded", null, false, false);
        }
    }
}
