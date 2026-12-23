package dev.hossam.reporthub.reporting.application;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Spec F6 D-2 (threat model DoS): at most one report per user and {@code max} in the whole app, so
 * PDF rendering can't take all memory or CPU. In memory: right for one container (ADR-007); several
 * instances would need a shared limit (accepted single-instance limit).
 */
@Component
public class ReportThrottle {

    private final int max;
    private final Set<Long> running = new HashSet<>();

    public ReportThrottle(@Value("${reporthub.reports.max-concurrent:2}") int max) {
        if (max < 1) {
            throw new IllegalArgumentException(
                    "reporthub.reports.max-concurrent must be at least 1");
        }
        this.max = max;
    }

    /** Held while one report renders; closing it twice gives back only one slot. */
    public interface Permit extends AutoCloseable {
        @Override
        void close();
    }

    /** Empty if this user already has a report running, or the app is at its limit. */
    public synchronized Optional<Permit> tryEnter(long userId) {
        if (running.size() >= max || running.contains(userId)) {
            return Optional.empty();
        }
        running.add(userId);
        AtomicBoolean closed = new AtomicBoolean();
        return Optional.of(() -> {
            if (closed.compareAndSet(false, true)) {
                leave(userId);
            }
        });
    }

    private synchronized void leave(long userId) {
        running.remove(userId);
    }
}
