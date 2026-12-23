package dev.hossam.reporthub.ingestion.application;

import dev.hossam.reporthub.shared.error.ApiException;
import dev.hossam.reporthub.shared.error.ErrorCode;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Memory budget (threat model: DoS, NFR-02): each file check may hold up to ~50 MB of a workbook's
 * shared texts, so only a few run at once; the others wait their turn, then get 503 SERVER_BUSY
 * instead of exhausting the server. Waiting costs nothing: requests run on virtual threads.
 */
@Component
public class UploadGate {

    private final Semaphore permits;
    private final Duration wait;
    private final Set<Long> activeUsers = ConcurrentHashMap.newKeySet();

    public UploadGate(
            @Value("${reporthub.uploads.max-concurrent-checks:2}") int maxConcurrent,
            @Value("${reporthub.uploads.busy-wait:30s}") Duration wait) {
        this.permits = new Semaphore(maxConcurrent, true); // fair: first come, first served
        this.wait = wait;
    }

    /** A permit to close when the check is over (try-with-resources). */
    public interface Permit extends AutoCloseable {
        @Override
        void close();
    }

    /**
     * One check per user at a time, so one account can't take every permit; then a shared permit.
     *
     * @throws ApiException 503 SERVER_BUSY when the user already has a check running, or no permit
     *     frees up in time
     */
    public Permit enter(long userId) {
        if (!activeUsers.add(userId)) {
            throw new ApiException(
                    ErrorCode.SERVER_BUSY,
                    "One of your files is still being checked. Wait for it to finish.");
        }
        try {
            if (!permits.tryAcquire(wait.toMillis(), TimeUnit.MILLISECONDS)) {
                activeUsers.remove(userId);
                throw new ApiException(
                        ErrorCode.SERVER_BUSY,
                        "Many files are being checked right now. Try again in a moment.");
            }
        } catch (InterruptedException e) {
            activeUsers.remove(userId);
            Thread.currentThread().interrupt();
            throw new ApiException(ErrorCode.SERVER_BUSY, "The upload was interrupted. Try again.");
        }
        return () -> {
            permits.release();
            activeUsers.remove(userId);
        };
    }
}
