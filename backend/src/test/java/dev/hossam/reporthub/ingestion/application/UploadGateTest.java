package dev.hossam.reporthub.ingestion.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.hossam.reporthub.shared.error.ApiException;
import dev.hossam.reporthub.shared.error.ErrorCode;
import java.time.Duration;
import org.junit.jupiter.api.Test;

/** Threat model (DoS): only a few file checks at once; the rest wait, then get 503. */
class UploadGateTest {

    @Test
    void NFR02_extraChecksWaitThenGetServerBusy() {
        UploadGate gate = new UploadGate(1, Duration.ofMillis(50));
        try (UploadGate.Permit first = gate.enter()) {
            assertThatThrownBy(gate::enter)
                    .isInstanceOf(ApiException.class)
                    .extracting(e -> ((ApiException) e).code())
                    .isEqualTo(ErrorCode.SERVER_BUSY);
        }
        try (UploadGate.Permit again = gate.enter()) { // released: free again
            assertThat(again).isNotNull();
        }
    }
}
