package dev.hossam.reporthub.ingestion.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.hossam.reporthub.shared.error.ApiException;
import dev.hossam.reporthub.shared.error.ErrorCode;
import java.time.Duration;
import org.junit.jupiter.api.Test;

/** Threat model (DoS): only a few file checks at once, one per user, each within a time budget. */
class UploadGateTest {

    private static ErrorCode code(Throwable e) {
        return ((ApiException) e).code();
    }

    @Test
    void NFR02_extraChecksWaitThenGetServerBusy() {
        UploadGate gate = new UploadGate(1, Duration.ofMillis(50));
        try (UploadGate.Permit first = gate.enter(1L)) {
            assertThatThrownBy(() -> gate.enter(2L))
                    .extracting(UploadGateTest::code)
                    .isEqualTo(ErrorCode.SERVER_BUSY);
        }
        try (UploadGate.Permit again = gate.enter(2L)) { // released: free again
            assertThat(again).isNotNull();
        }
    }

    @Test
    void NFR02_oneCheckPerUser() {
        UploadGate gate = new UploadGate(5, Duration.ofMillis(50));
        try (UploadGate.Permit first = gate.enter(1L)) {
            assertThatThrownBy(() -> gate.enter(1L))
                    .extracting(UploadGateTest::code)
                    .isEqualTo(ErrorCode.SERVER_BUSY);
            try (UploadGate.Permit other = gate.enter(2L)) { // other users aren't blocked
                assertThat(other).isNotNull();
            }
        }
        try (UploadGate.Permit later = gate.enter(1L)) {
            assertThat(later).isNotNull();
        }
    }

    @Test
    void NFR02_deadlineStopsAnEndlessCheck() {
        CheckDeadline.in(Duration.ofMinutes(1)).check(); // within budget: nothing happens
        assertThatThrownBy(() -> CheckDeadline.in(Duration.ZERO).check())
                .isInstanceOf(CheckDeadline.Exceeded.class);
    }
}
