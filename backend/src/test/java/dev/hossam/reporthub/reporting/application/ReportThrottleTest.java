package dev.hossam.reporthub.reporting.application;

import static org.assertj.core.api.Assertions.assertThat;

import dev.hossam.reporthub.reporting.application.ReportThrottle.Permit;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Spec F6 D-2 (threat model DoS): one report per user, two in the whole app. */
class ReportThrottleTest {

    @Test
    void US12_reportThrottleOnePerUserTwoOverall() {
        ReportThrottle throttle = new ReportThrottle(2);

        Optional<Permit> nour = throttle.tryEnter(1);
        assertThat(nour).isPresent();
        assertThat(throttle.tryEnter(1)).isEmpty(); // nour again, while hers runs

        Optional<Permit> sara = throttle.tryEnter(2);
        assertThat(sara).isPresent();
        assertThat(throttle.tryEnter(3)).isEmpty(); // a third user: the app is full

        sara.get().close();
        Optional<Permit> omar = throttle.tryEnter(3);
        assertThat(omar).isPresent();

        nour.get().close();
        nour.get().close(); // closing twice gives back only one slot
        assertThat(throttle.tryEnter(1)).isPresent();
        assertThat(throttle.tryEnter(4)).isEmpty();
    }
}
