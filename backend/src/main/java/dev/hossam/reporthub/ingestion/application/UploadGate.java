package dev.hossam.reporthub.ingestion.application;

import dev.hossam.reporthub.shared.error.ApiException;
import dev.hossam.reporthub.shared.error.ErrorCode;
import java.time.Duration;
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

    public Permit enter() {
        try {
            if (!permits.tryAcquire(wait.toMillis(), TimeUnit.MILLISECONDS)) {
                throw new ApiException(
                        ErrorCode.SERVER_BUSY,
                        "Many files are being checked right now. Try again in a moment.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiException(ErrorCode.SERVER_BUSY, "The upload was interrupted. Try again.");
        }
        return permits::release;
    }
}
